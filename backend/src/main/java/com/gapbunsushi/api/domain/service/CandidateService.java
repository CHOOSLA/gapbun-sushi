package com.gapbunsushi.api.domain.service;

import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import com.gapbunsushi.api.domain.model.CachedRestaurantRecord;
import com.gapbunsushi.api.domain.model.CandidateSnapshot;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.infra.google.GooglePlacesClient;
import com.gapbunsushi.api.infra.google.UpstreamPlacesException;
import com.gapbunsushi.api.web.dto.CandidateItemDto;
import com.gapbunsushi.api.web.dto.CandidateResponse;
import com.github.benmanes.caffeine.cache.Cache;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CandidateService {

    private static final Logger log = LoggerFactory.getLogger(CandidateService.class);

    private final RestaurantRepository restaurantRepository;
    private final SyncedGridCellRepository syncedGridCellRepository;
    private final GooglePlacesClient googlePlacesClient;
    private final GeoCalculator geoCalculator;
    private final SearchAreaPlanner searchAreaPlanner;
    private final TokyoOpeningHoursEvaluator openingHoursEvaluator;
    private final RestaurantJsonCodec jsonCodec;
    private final Cache<String, CandidateSnapshot> gridCandidatesCache;
    private final TransactionTemplate transactionTemplate;
    private final long gridTtlDays;
    private final Clock clock;
    private final ConcurrentMap<String, CompletableFuture<Void>> runningCollections = new ConcurrentHashMap<>();
    private final Object upsertLock = new Object();

    @Autowired
    public CandidateService(
            RestaurantRepository restaurantRepository,
            SyncedGridCellRepository syncedGridCellRepository,
            GooglePlacesClient googlePlacesClient,
            GeoCalculator geoCalculator,
            SearchAreaPlanner searchAreaPlanner,
            TokyoOpeningHoursEvaluator openingHoursEvaluator,
            RestaurantJsonCodec jsonCodec,
            Cache<String, CandidateSnapshot> gridCandidatesCache,
            TransactionTemplate transactionTemplate,
            @Value("${app.places.grid-ttl-days:7}") long gridTtlDays,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.syncedGridCellRepository = syncedGridCellRepository;
        this.googlePlacesClient = googlePlacesClient;
        this.geoCalculator = geoCalculator;
        this.searchAreaPlanner = searchAreaPlanner;
        this.openingHoursEvaluator = openingHoursEvaluator;
        this.jsonCodec = jsonCodec;
        this.gridCandidatesCache = gridCandidatesCache;
        this.transactionTemplate = transactionTemplate;
        this.gridTtlDays = gridTtlDays;
        this.clock = clock;
    }

    public CandidateResponse findCandidates(
            double lat,
            double lng,
            int radiusMeters,
            FoodMood mood,
            boolean relaxQuality,
            int depth
    ) {
        long startNanos = System.nanoTime();
        Instant now = Instant.now(clock);

        String areaKey = searchAreaPlanner.firstSearchKey(lat, lng, radiusMeters, mood);
        // 같은 격자라도 위치가 다르면 반경 끝의 식당과 남은 구역이 다르다
        String cacheKey = areaKey + "@" + lat + "," + lng;

        // Tier 1: Pure in-memory Caffeine lookup (0 JDBC connections, 0 SQL, 0 JSON parsing)
        CandidateSnapshot snapshot = gridCandidatesCache.getIfPresent(cacheKey);
        boolean wantsNextTile = snapshot != null && snapshot.remaining() > 0 && snapshot.depth() < depth;
        if (snapshot != null && (wantsNextTile || !allUsableAt(snapshot.records(), now))) {
            // 다음 구역을 요청했거나, 캐시에 실린 뒤 영업 정보 기한이 지났으므로 다시 읽는다
            snapshot = null;
        }
        boolean cacheHit = (snapshot != null);

        if (snapshot == null) {
            CacheLoadResult loaded = loadFromDbOrUpstream(lat, lng, radiusMeters, mood, depth, areaKey, now);
            snapshot = loaded.snapshot();
            cacheHit = loaded.dbHitWithoutUpstream();
            if (loaded.cacheable()) {
                gridCandidatesCache.put(cacheKey, snapshot);
            }
        }
        List<CachedRestaurantRecord> records = snapshot.records();

        double minRating = relaxQuality ? 3.0 : 3.8;
        int minRatingCount = relaxQuality ? 5 : 30;

        // 어느 필터에서 몇 곳이 빠졌는지 남긴다 (실데이터가 0장일 때 원인 추적용)
        int droppedQuality = 0;
        int droppedDistance = 0;
        int droppedPhoto = 0;
        int droppedClosed = 0;
        List<ScoredCandidate> passed = new ArrayList<>();
        for (CachedRestaurantRecord record : records) {
            if (record.rating() < minRating || record.userRatingCount() < minRatingCount) {
                droppedQuality++;
                continue;
            }
            int distanceMeters = geoCalculator.distanceMeters(lat, lng, record.lat(), record.lng());
            if (distanceMeters > radiusMeters) {
                droppedDistance++;
                continue;
            }
            if (record.photoRefs().isEmpty()) {
                droppedPhoto++;
                continue;
            }
            var opening = evaluateOpening(record, now);
            if (!opening.isOpenNow()) {
                droppedClosed++;
                continue;
            }

            List<String> proxyPhotos = record.photoRefs().stream()
                    .limit(3)
                    .map(ref -> "/api/v1/photos?ref=" + URLEncoder.encode(ref, StandardCharsets.UTF_8) + "&w=720")
                    .toList();

            // 여러 카테고리에 걸친 식당은 사용자가 고른 카테고리로 표시한다
            FoodMood categoryEnum = (mood == FoodMood.ALL) ? resolveCategoryEnum(record.category()) : mood;
            CandidateItemDto dto = new CandidateItemDto(
                    record.placeId(),
                    record.nameKo(),
                    record.nameLocal(),
                    categoryEnum.getId(),
                    categoryEnum.getLabelKo(),
                    new CandidateItemDto.LocationPoint(record.lat(), record.lng()),
                    distanceMeters,
                    geoCalculator.walkingMinutes(distanceMeters),
                    proxyPhotos,
                    record.rating(),
                    record.userRatingCount(),
                    record.priceLabel(),
                    true,
                    opening.closesAtIso(),
                    opening.closesAtLabel(),
                    opening.isClosingSoon(),
                    buildWalkingDirectionsUrl(record.lat(), record.lng(), record.placeId()),
                    record.shortAddress()
            );

            double score = (record.rating() * 20.0)
                    + Math.min(15.0, Math.log10(Math.max(10, record.userRatingCount())) * 4.0)
                    - (distanceMeters / 60.0);
            passed.add(new ScoredCandidate(dto, score));
        }

        log.debug("candidates area={} loaded={} droppedQuality={} droppedDistance={} droppedPhoto={} droppedClosed={} passed={}",
                areaKey, records.size(),
                droppedQuality, droppedDistance, droppedPhoto, droppedClosed, passed.size());

        passed.sort(Comparator.comparingDouble(ScoredCandidate::score).reversed());
        List<CandidateItemDto> items = passed.stream()
                .map(ScoredCandidate::dto)
                .toList();

        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        String dataMode = googlePlacesClient.isConfigured() ? "live" : "mock";

        return new CandidateResponse(
                dataMode,
                cacheHit,
                elapsedMs,
                new CandidateResponse.QueryContext(lat, lng, radiusMeters, mood.getId()),
                snapshot.depth(),
                snapshot.remaining(),
                items
        );
    }

    private CacheLoadResult loadFromDbOrUpstream(
            double lat,
            double lng,
            int radiusMeters,
            FoodMood mood,
            int depth,
            String areaKey,
            Instant now
    ) {
        if (!googlePlacesClient.isConfigured()) {
            List<CachedRestaurantRecord> seeds = readRecords(lat, lng, radiusMeters, mood, now);
            return new CacheLoadResult(new CandidateSnapshot(seeds, 0, 0), true, true);
        }

        Supplier<SearchAreaPlanner.Progress> currentProgress =
                () -> searchAreaPlanner.progressAt(lat, lng, radiusMeters, mood, now);
        SearchAreaPlanner.Progress progress = currentProgress.get();
        boolean dbHitWithoutUpstream = true;
        UpstreamPlacesException firstSearchFailure = null;

        if (!progress.firstSearchDone()) {
            try {
                SearchAreaPlanner.SearchArea area = searchAreaPlanner.firstSearchArea(lat, lng, radiusMeters);
                dbHitWithoutUpstream = !collectOnce(areaKey, area, mood, now);
                progress = currentProgress.get();
            } catch (UpstreamPlacesException ex) {
                dbHitWithoutUpstream = false;
                firstSearchFailure = ex;
            }
        }
        if (progress.remaining() > 0 && progress.depth() < depth) {
            if (firstSearchFailure != null) {
                // 방금 실패했으므로 구역까지 잇달아 호출하지 않고 더 불러오지 못했다고 알린다
                throw firstSearchFailure;
            }
            SearchTile tile = progress.nextTile();
            if (collectOnce(tile.key(mood.getId()), searchAreaPlanner.tileArea(tile), mood, now)) {
                dbHitWithoutUpstream = false;
            }
            progress = currentProgress.get();
        }

        List<CachedRestaurantRecord> records = readRecords(lat, lng, radiusMeters, mood, now);
        if (firstSearchFailure != null) {
            if (records.isEmpty()) {
                throw firstSearchFailure;
            }
            log.warn("area={} 첫 조회 실패, 저장된 식당 {}곳으로 응답", areaKey, records.size());
        }
        CandidateSnapshot snapshot = new CandidateSnapshot(records, progress.depth(), progress.remaining());
        return new CacheLoadResult(snapshot, dbHitWithoutUpstream, firstSearchFailure == null);
    }

    /**
     * 같은 범위의 수집이 겹치면 한 요청만 Google 을 호출하고, 나머지는 그 결과나 실패를 함께 받는다.
     * 이 요청이 직접 수집했으면 true 를 돌려준다.
     */
    private boolean collectOnce(String collectionKey, SearchAreaPlanner.SearchArea area, FoodMood mood, Instant now) {
        CompletableFuture<Void> mine = new CompletableFuture<>();
        CompletableFuture<Void> running = runningCollections.putIfAbsent(collectionKey, mine);
        if (running != null) {
            try {
                running.join();
                return false;
            } catch (CompletionException ex) {
                throw ex.getCause() instanceof RuntimeException cause ? cause : ex;
            }
        }
        try {
            // 앞선 수집이 막 끝난 뒤일 수 있으므로 기록을 다시 본다
            boolean needed = !isCollected(collectionKey, now);
            if (needed) {
                collect(collectionKey, area, mood, now);
            }
            mine.complete(null);
            return needed;
        } catch (Throwable ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } finally {
            runningCollections.remove(collectionKey, mine);
        }
    }

    private boolean isCollected(String collectionKey, Instant now) {
        return syncedGridCellRepository.findById(collectionKey)
                .filter(record -> record.isValidAt(now))
                .isPresent();
    }

    private List<CachedRestaurantRecord> readRecords(
            double lat, double lng, int radiusMeters, FoodMood mood, Instant now
    ) {
        GeoCalculator.BoundingBox box = geoCalculator.boundingBox(lat, lng, radiusMeters);
        List<RestaurantEntity> entities = (mood == FoodMood.ALL)
                ? restaurantRepository.findMealPlacesWithinBoundingBox(
                        box.minLat(), box.maxLat(), box.minLng(), box.maxLng(), FoodMood.CAFE.getId()
                )
                : restaurantRepository.findWithinBoundingBoxAndCategory(
                        box.minLat(), box.maxLat(), box.minLng(), box.maxLng(), mood.getId()
                );

        List<CachedRestaurantRecord> snapshots = entities.stream()
                .map(e -> new CachedRestaurantRecord(
                        e.getPlaceId(),
                        e.getNameKo(),
                        e.getNameLocal(),
                        e.getCategory(),
                        e.getLat(),
                        e.getLng(),
                        e.getRating(),
                        e.getUserRatingCount(),
                        e.getPriceLabel(),
                        e.getShortAddress(),
                        List.copyOf(jsonCodec.readPhotoRefs(e.getPhotoRefsJson())),
                        List.copyOf(jsonCodec.readOpeningPeriods(e.getOpeningPeriodsJson())),
                        e.getLastKnownOpenNow(),
                        jsonCodec.readDatedPeriods(e.getDatedPeriodsJson()),
                        e.getHoursValidUntil()
                ))
                .filter(record -> isUsableAt(record, now))
                .toList();

        log.debug("loaded mood={} radius={} rows={} droppedStale={}",
                mood.getId(), radiusMeters, entities.size(), entities.size() - snapshots.size());

        return snapshots;
    }

    private void collect(String collectionKey, SearchAreaPlanner.SearchArea area, FoodMood mood, Instant now) {
        var upstream = googlePlacesClient.fetchPlaces(
                area.lat(), area.lng(), area.radiusMeters(), mood, area.box(), now
        );
        Instant validUntil = syncValidUntil(now);
        log.debug("collected key={} places={} truncated={}",
                collectionKey, upstream.places().size(), upstream.truncated());

        // 카테고리가 다른 검색이 같은 식당을 동시에 새로 저장하면 기본 키가 충돌하므로 저장은 하나씩 한다
        synchronized (upsertLock) {
            transactionTemplate.executeWithoutResult(status -> {
                upsertPlaces(upstream.places(), mood, now, validUntil);
                markCollected(collectionKey, now, validUntil, upstream.truncated());
            });
        }
        gridCandidatesCache.invalidateAll();
    }

    private boolean allUsableAt(List<CachedRestaurantRecord> records, Instant now) {
        return records.stream().allMatch(record -> isUsableAt(record, now));
    }

    /** 시드 식당에는 기한이 없으므로 실데이터 모드에서만 영업 정보 기한을 따진다. */
    private boolean isUsableAt(CachedRestaurantRecord record, Instant now) {
        return !googlePlacesClient.isConfigured() || record.hasValidHoursAt(now);
    }

    private TokyoOpeningHoursEvaluator.OpeningEvaluation evaluateOpening(CachedRestaurantRecord record, Instant now) {
        if (record.datedPeriods() != null && record.hasValidHoursAt(now)) {
            return openingHoursEvaluator.evaluateDated(record.datedPeriods(), record.openingPeriods(), now);
        }
        return openingHoursEvaluator.evaluate(record.openingPeriods(), record.lastKnownOpenNow(), now);
    }

    /** 날짜별 영업시간이 끝나는 시각을 넘겨 재사용하지 않는다. */
    private Instant syncValidUntil(Instant now) {
        Instant ttlEnd = now.plus(Duration.ofDays(gridTtlDays));
        Instant hoursEnd = openingHoursEvaluator.currentHoursValidUntil(now);
        return ttlEnd.isBefore(hoursEnd) ? ttlEnd : hoursEnd;
    }

    private void upsertPlaces(
            List<GooglePlacesClient.NormalizedUpstreamPlace> places,
            FoodMood mood,
            Instant now,
            Instant validUntil
    ) {
        for (var p : places) {
            String photosJson = jsonCodec.writePhotoRefs(p.photoRefs());
            String periodsJson = jsonCodec.writeOpeningPeriods(p.openingPeriods());
            RestaurantEntity entity = restaurantRepository.findById(p.placeId()).orElse(null);
            if (entity == null) {
                entity = restaurantRepository.save(new RestaurantEntity(
                        p.placeId(), p.nameKo(), p.nameLocal() != null ? p.nameLocal() : p.nameKo(), p.category(),
                        p.lat(), p.lng(), p.rating(), p.userRatingCount(),
                        p.priceLabel(), p.shortAddress(), photosJson, periodsJson,
                        p.openNowSnapshot(), now
                ));
            } else {
                // 전체 검색은 장르 단서가 적으므로 카테고리 검색이 정한 값을 덮어쓰지 않는다.
                // 카페로 저장된 곳이 전체 검색에 나오면 식당으로 바뀐 것이므로 새 값을 쓴다.
                boolean keepCategory = mood == FoodMood.ALL && !entity.getMoods().isEmpty()
                        && !FoodMood.CAFE.getId().equals(entity.getCategory());
                entity.updateFromUpstream(
                        p.nameKo(),
                        p.nameLocal() != null ? p.nameLocal() : entity.getNameLocal(),
                        keepCategory ? entity.getCategory() : p.category(),
                        p.lat(), p.lng(), p.rating(), p.userRatingCount(),
                        p.priceLabel(), p.shortAddress(), photosJson, periodsJson,
                        p.openNowSnapshot(), now
                );
            }
            entity.updateCurrentHours(jsonCodec.writeDatedPeriods(p.datedPeriods()), validUntil);
            if (mood != FoodMood.ALL) {
                if (p.belongsToRequestedMood()) {
                    entity.addMood(mood.getId());
                } else {
                    entity.removeMood(mood.getId());
                }
            }
        }
    }

    private void markCollected(String collectionKey, Instant now, Instant expiresAt, boolean truncated) {
        syncedGridCellRepository.findById(collectionKey).ifPresentOrElse(
                record -> record.refresh(now, expiresAt, truncated),
                () -> syncedGridCellRepository.save(
                        new SyncedGridCellEntity(collectionKey, now, expiresAt, truncated)
                )
        );
    }

    private FoodMood resolveCategoryEnum(String rawCategory) {
        for (FoodMood m : FoodMood.values()) {
            if (m.getId().equalsIgnoreCase(rawCategory)) {
                return m;
            }
        }
        return FoodMood.OTHER;
    }

    private String buildWalkingDirectionsUrl(double lat, double lng, String placeId) {
        String base = String.format(
                Locale.ROOT,
                "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=walking",
                lat,
                lng
        );
        if (placeId != null && !placeId.startsWith("ChIJ_seed_")) {
            return base + "&destination_place_id=" + URLEncoder.encode(placeId, StandardCharsets.UTF_8);
        }
        return base;
    }

    private record CacheLoadResult(CandidateSnapshot snapshot, boolean dbHitWithoutUpstream, boolean cacheable) {
    }

    private record ScoredCandidate(CandidateItemDto dto, double score) {
    }
}
