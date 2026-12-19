package com.gapbunsushi.api.domain.service;

import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.WalkingRadiusStep;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 도보 반경 안에서 무엇을 이미 수집했고 다음에 어느 구역을 수집할지 정한다. */
@Component
public class SearchAreaPlanner {

    // 첫 조회는 격자의 중심에서 이만큼 넓게 보내, 같은 격자 어디에서 요청해도 도보 반경이 그 원에 들어가게 한다
    private static final int GRID_MARGIN_METERS = 80;
    // 깊은 단계를 그만큼 멀리 있는 것으로 쳐서, 한 곳만 파고들지 않고 주변을 고르게 넓힌다
    private static final int LEVEL_PENALTY_METERS = 400;

    private final SyncedGridCellRepository syncedGridCellRepository;
    private final GeoCalculator geoCalculator;

    public SearchAreaPlanner(SyncedGridCellRepository syncedGridCellRepository, GeoCalculator geoCalculator) {
        this.syncedGridCellRepository = syncedGridCellRepository;
        this.geoCalculator = geoCalculator;
    }

    /** 외부 검색 한 번이 덮는 범위. 장소 타입 검색은 원을, 문구 검색은 사각형을 쓴다. */
    public record SearchArea(double lat, double lng, int radiusMeters, GeoCalculator.BoundingBox box) {
    }

    /**
     * depth 와 remaining 은 반경에 걸치는 구역 가운데 수집한 수와 남은 수다.
     * nextTile 은 다음에 수집할 구역이며, 남은 구역이 없으면 null 이다.
     */
    public record Progress(boolean firstSearchDone, int depth, int remaining, SearchTile nextTile) {
    }

    public String firstSearchKey(double lat, double lng, int radiusMeters, FoodMood mood) {
        return firstSearchKey(geoCalculator.gridKey(lat, lng, mood.getId()), radiusMeters);
    }

    public SearchArea firstSearchArea(double lat, double lng, int radiusMeters) {
        double centerLat = geoCalculator.gridCenter(lat);
        double centerLng = geoCalculator.gridCenter(lng);
        int searchRadius = radiusMeters + GRID_MARGIN_METERS;
        return new SearchArea(
                centerLat, centerLng, searchRadius, geoCalculator.boundingBox(centerLat, centerLng, searchRadius)
        );
    }

    public SearchArea tileArea(SearchTile tile) {
        GeoCalculator.BoundingBox bounds = tile.bounds();
        // 원은 구역의 모서리까지 덮어야 한다
        int radiusMeters = 1 + geoCalculator.distanceMeters(
                bounds.centerLat(), bounds.centerLng(), bounds.minLat(), bounds.minLng()
        );
        return new SearchArea(bounds.centerLat(), bounds.centerLng(), radiusMeters, bounds);
    }

    public Progress progressAt(double lat, double lng, int radiusMeters, FoodMood mood, Instant now) {
        Collection<SyncedGridCellEntity> firstSearches = findValid(
                coveringFirstSearchKeys(lat, lng, radiusMeters, mood), now
        ).values();
        if (firstSearches.stream().anyMatch(search -> !search.isTruncated())) {
            return new Progress(true, 0, 0, null);
        }

        int depth = 0;
        int remaining = 0;
        SearchTile nextTile = null;
        double nextCost = Double.MAX_VALUE;
        List<SearchTile> tiles = tilesWithin(lat, lng, radiusMeters, mood);
        while (!tiles.isEmpty()) {
            Map<String, SyncedGridCellEntity> collected = findValid(
                    tiles.stream().map(tile -> tile.key(mood.getId())).toList(), now
            );
            List<SearchTile> smallerTiles = new ArrayList<>();
            for (SearchTile tile : tiles) {
                SyncedGridCellEntity record = collected.get(tile.key(mood.getId()));
                if (record == null) {
                    remaining++;
                    double cost = distanceToCenter(lat, lng, tile) + tile.level() * LEVEL_PENALTY_METERS;
                    if (cost < nextCost) {
                        nextTile = tile;
                        nextCost = cost;
                    }
                    continue;
                }
                depth++;
                if (record.isTruncated() && tile.level() < SearchTile.MAX_LEVEL) {
                    tile.split().stream()
                            .filter(smaller -> touchesCircle(lat, lng, radiusMeters, smaller))
                            .forEach(smallerTiles::add);
                }
            }
            tiles = smallerTiles;
        }
        return new Progress(!firstSearches.isEmpty(), depth, remaining, nextTile);
    }

    private static String firstSearchKey(String gridKey, int radiusMeters) {
        return gridKey + ":" + radiusMeters;
    }

    /** 지금 원을 모두 덮는 첫 조회의 키. 같은 자리에서 더 넓은 반경으로 조회한 기록도 쓴다. */
    private List<String> coveringFirstSearchKeys(double lat, double lng, int radiusMeters, FoodMood mood) {
        List<String> keys = new ArrayList<>();
        for (String gridKey : geoCalculator.gridKeysWithin(lat, lng, mood.getId(), GRID_MARGIN_METERS)) {
            for (WalkingRadiusStep step : WalkingRadiusStep.values()) {
                if (step.getMeters() >= radiusMeters) {
                    keys.add(firstSearchKey(gridKey, step.getMeters()));
                }
            }
        }
        return keys;
    }

    private Map<String, SyncedGridCellEntity> findValid(Collection<String> keys, Instant now) {
        return syncedGridCellRepository.findAllById(keys).stream()
                .filter(record -> record.isValidAt(now))
                .collect(Collectors.toMap(SyncedGridCellEntity::getGridKey, Function.identity()));
    }

    private List<SearchTile> tilesWithin(double lat, double lng, int radiusMeters, FoodMood mood) {
        // 전체 검색은 식당이 많아 거의 항상 잘리므로 한 단계 작은 구역부터 시작한다
        int level = mood == FoodMood.ALL ? 1 : 0;
        GeoCalculator.BoundingBox box = geoCalculator.boundingBox(lat, lng, radiusMeters);
        SearchTile low = SearchTile.at(box.minLat(), box.minLng(), level);
        SearchTile high = SearchTile.at(box.maxLat(), box.maxLng(), level);
        List<SearchTile> tiles = new ArrayList<>();
        for (long row = low.row(); row <= high.row(); row++) {
            for (long col = low.col(); col <= high.col(); col++) {
                SearchTile tile = new SearchTile(level, row, col);
                if (touchesCircle(lat, lng, radiusMeters, tile)) {
                    tiles.add(tile);
                }
            }
        }
        return tiles;
    }

    private boolean touchesCircle(double lat, double lng, int radiusMeters, SearchTile tile) {
        GeoCalculator.BoundingBox bounds = tile.bounds();
        double nearestLat = Math.min(Math.max(lat, bounds.minLat()), bounds.maxLat());
        double nearestLng = Math.min(Math.max(lng, bounds.minLng()), bounds.maxLng());
        return geoCalculator.distanceMeters(lat, lng, nearestLat, nearestLng) <= radiusMeters;
    }

    private int distanceToCenter(double lat, double lng, SearchTile tile) {
        GeoCalculator.BoundingBox bounds = tile.bounds();
        return geoCalculator.distanceMeters(lat, lng, bounds.centerLat(), bounds.centerLng());
    }
}
