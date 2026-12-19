package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.domain.service.SearchAreaPlanner.Progress;
import com.gapbunsushi.api.domain.service.SearchAreaPlanner.SearchArea;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

@DataJpaTest
@Import({SearchAreaPlanner.class, GeoCalculator.class})
class SearchAreaPlannerTest {

    private static final Instant NOW = Instant.parse("2026-12-20T03:00:00Z");
    private static final Instant VALID_UNTIL = NOW.plusSeconds(3_600);
    private static final double TENJIN_LAT = 33.5913;
    private static final double TENJIN_LNG = 130.3986;

    @Autowired
    private SearchAreaPlanner planner;

    @Autowired
    private GeoCalculator geoCalculator;

    @Autowired
    private SyncedGridCellRepository repository;

    @Test
    void startsWithTheTileAroundTheUserAndWidensOutward() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);

        Progress progress = progressAt(800);
        assertThat(progress.firstSearchDone()).isTrue();
        assertThat(progress.depth()).isZero();
        assertThat(progress.nextTile()).isEqualTo(SearchTile.at(TENJIN_LAT, TENJIN_LNG, 1));

        // 결과가 잘리지 않은 구역은 나누지 않고 다음으로 가까운 구역으로 넘어간다
        double lastDistance = 0;
        for (int depth = 1; progress.remaining() > 0; depth++) {
            double distance = distanceTo(progress.nextTile());
            assertThat(progress.nextTile().level()).isEqualTo(1);
            assertThat(distance).isGreaterThanOrEqualTo(lastDistance);
            lastDistance = distance;
            int remaining = progress.remaining();
            collect(progress.nextTile(), false);
            progress = progressAt(800);
            assertThat(progress.depth()).isEqualTo(depth);
            assertThat(progress.remaining()).isEqualTo(remaining - 1);
        }
        assertThat(progress.nextTile()).isNull();
        assertThat(progress.depth()).isGreaterThan(10);
    }

    @Test
    void splitsOnlyTruncatedTilesAndStopsAtTheSmallestSize() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);

        // 한 지점에 식당이 끝없이 몰린 경우: 그 지점을 포함한 구역만 계속 잘린다
        Set<SearchTile> truncated = new LinkedHashSet<>();
        Progress progress = progressAt(400);
        while (progress.remaining() > 0) {
            SearchTile tile = progress.nextTile();
            boolean containsTenjin = tile.equals(SearchTile.at(TENJIN_LAT, TENJIN_LNG, tile.level()));
            if (containsTenjin) {
                truncated.add(tile);
            }
            collect(tile, containsTenjin);
            progress = progressAt(400);
        }

        assertThat(truncated).extracting(SearchTile::level).containsExactly(1, 2, 3, SearchTile.MAX_LEVEL);
    }

    @Test
    void looksAroundBeforeDiggingIntoACrowdedSpot() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);
        SearchTile crowded = progressAt(800).nextTile();
        collect(crowded, true);

        // 잘린 구역을 곧바로 나누지 않고, 바로 옆 구역들을 먼저 본다
        for (int i = 0; i < 3; i++) {
            SearchTile next = progressAt(800).nextTile();
            assertThat(next.level()).isEqualTo(crowded.level());
            collect(next, false);
        }
        List<SearchTile> later = new ArrayList<>();
        for (Progress progress = progressAt(800); progress.remaining() > 0; progress = progressAt(800)) {
            later.add(progress.nextTile());
            collect(progress.nextTile(), false);
        }
        assertThat(later).containsAll(crowded.split());
        assertThat(later.indexOf(crowded.split().get(0))).isLessThan(later.size() - 1);
    }

    @Test
    void coversTheWholeCircleWithoutOverlap() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);
        Set<SearchTile> tiles = new LinkedHashSet<>();
        for (Progress progress = progressAt(800); progress.remaining() > 0; progress = progressAt(800)) {
            assertThat(tiles.add(progress.nextTile())).isTrue();
            // 절반쯤은 잘린 것으로 두어 크기가 다른 구역이 섞이게 한다
            collect(progress.nextTile(), progress.nextTile().row() % 2 == 0);
        }

        for (int angle = 0; angle < 360; angle += 5) {
            for (int meters = 20; meters < 800; meters += 60) {
                double lat = TENJIN_LAT + meters * Math.cos(Math.toRadians(angle)) / 111_320.0;
                double lng = TENJIN_LNG + meters * Math.sin(Math.toRadians(angle)) / (111_320.0 * 0.833);
                long completeTiles = tiles.stream()
                        .filter(tile -> tile.row() % 2 != 0 || tile.level() == SearchTile.MAX_LEVEL)
                        .filter(tile -> tile.equals(SearchTile.at(lat, lng, tile.level())))
                        .count();
                assertThat(completeTiles).as("%d도 %dm", angle, meters).isEqualTo(1);
            }
        }
    }

    @Test
    void doesNotSplitTheAreaWhenTheFirstSearchReturnedEverything() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, false);

        assertThat(progressAt(800)).isEqualTo(new Progress(true, 0, 0, null));
        // 같은 자리에서 반경을 좁혀도 이미 다 받은 범위 안이다
        assertThat(progressAt(400)).isEqualTo(new Progress(true, 0, 0, null));
        assertThat(progressAt(1200).firstSearchDone()).isFalse();
    }

    @Test
    void reusesAFirstSearchOnlyWhileItCoversTheWholeCircle() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);
        SearchArea searched = planner.firstSearchArea(TENJIN_LAT, TENJIN_LNG, 800);

        int reused = 0;
        for (double moved = -0.0020; moved <= 0.0020; moved += 0.0001) {
            double lat = TENJIN_LAT + moved;
            double lng = TENJIN_LNG + moved / 2;
            boolean covered = geoCalculator.distanceMeters(lat, lng, searched.lat(), searched.lng()) + 800
                    <= searched.radiusMeters();
            boolean done = planner.progressAt(lat, lng, 800, FoodMood.ALL, NOW).firstSearchDone();
            assertThat(done).as("%.4f도 옮긴 위치", moved).isEqualTo(covered);
            reused += done ? 1 : 0;
        }
        assertThat(reused).isGreaterThan(5);
        assertThat(planner.progressAt(TENJIN_LAT, TENJIN_LNG, 800, FoodMood.RAMEN, NOW).firstSearchDone()).isFalse();
    }

    @Test
    void collectsAgainAfterTheRecordsExpire() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);
        collect(progressAt(800).nextTile(), false);

        Progress expired = planner.progressAt(TENJIN_LAT, TENJIN_LNG, 800, FoodMood.ALL, VALID_UNTIL);

        assertThat(expired.firstSearchDone()).isFalse();
        assertThat(expired.depth()).isZero();
        assertThat(expired.nextTile()).isEqualTo(SearchTile.at(TENJIN_LAT, TENJIN_LNG, 1));
    }

    @Test
    void tilesCollectedFromOnePositionCountForANeighbour() {
        firstSearch(TENJIN_LAT, TENJIN_LNG, true);
        collect(progressAt(800).nextTile(), false);

        Progress neighbour = planner.progressAt(TENJIN_LAT + 0.001, TENJIN_LNG + 0.001, 800, FoodMood.ALL, NOW);

        assertThat(neighbour.depth()).isEqualTo(1);
        assertThat(neighbour.nextTile()).isNotEqualTo(SearchTile.at(TENJIN_LAT, TENJIN_LNG, 1));
    }

    private Progress progressAt(int radiusMeters) {
        return planner.progressAt(TENJIN_LAT, TENJIN_LNG, radiusMeters, FoodMood.ALL, NOW);
    }

    private double distanceTo(SearchTile tile) {
        GeoCalculator.BoundingBox bounds = tile.bounds();
        return geoCalculator.distanceMeters(TENJIN_LAT, TENJIN_LNG, bounds.centerLat(), bounds.centerLng());
    }

    private void firstSearch(double lat, double lng, boolean truncated) {
        save(planner.firstSearchKey(lat, lng, 800, FoodMood.ALL), truncated);
    }

    private void collect(SearchTile tile, boolean truncated) {
        save(tile.key("all"), truncated);
    }

    private void save(String key, boolean truncated) {
        repository.save(new SyncedGridCellEntity(key, NOW, VALID_UNTIL, truncated));
    }
}
