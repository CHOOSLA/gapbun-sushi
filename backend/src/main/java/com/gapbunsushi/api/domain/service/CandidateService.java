package com.gapbunsushi.api.domain.service;

import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import com.gapbunsushi.api.domain.model.CachedRestaurantRecord;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.infra.google.GooglePlacesClient;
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
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CandidateService {

    private static final Logger log = LoggerFactory.getLogger(CandidateService.class);
    private static final int SYNC_LOCK_COUNT = 64;

    private final RestaurantRepository restaurantRepository;
    private final SyncedGridCellRepository syncedGridCellRepository;
    private final GooglePlacesClient googlePlacesClient;
    private final GeoCalculator geoCalculator;
    private final TokyoOpeningHoursEvaluator openingHoursEvaluator;
    private final RestaurantJsonCodec jsonCodec;
    private final Cache<String, List<CachedRestaurantRecord>> gridCandidatesCache;
    private final TransactionTemplate transactionTemplate;
    private final long gridTtlDays;
    private final Clock clock;
    private final Object[] syncLocks = Stream.generate(Object::new).limit(SYNC_LOCK_COUNT).toArray();
    private final Object upsertLock = new Object();

    @Autowired
    public CandidateService(
            RestaurantRepository restaurantRepository,
            SyncedGridCellRepository syncedGridCellRepository,
            GooglePlacesClient googlePlacesClient,
            GeoCalculator geoCalculator,
            TokyoOpeningHoursEvaluator openingHoursEvaluator,
            RestaurantJsonCodec jsonCodec,
            Cache<String, List<CachedRestaurantRecord>> gridCandidatesCache,
            TransactionTemplate transactionTemplate,
            @Value("${app.places.grid-ttl-days:7}") long gridTtlDays,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.syncedGridCellRepository = syncedGridCellRepository;
        this.googlePlacesClient = googlePlacesClient;
        this.geoCalculator = geoCalculator;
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
            boolean relaxQuality
    ) {
        long startNanos = System.nanoTime();
        Instant now = Instant.now(clock);

        String syncGridKey = geoCalculator.gridKey(lat, lng, mood.getId());
        String hotCacheKey = syncGridKey + ":" + radiusMeters;

        // Tier 1: Pure in-memory Caffeine lookup (0 JDBC connections, 0 SQL, 0 JSON parsing)
        List<CachedRestaurantRecord> records = gridCandidatesCache.getIfPresent(hotCacheKey);
        if (records != null && !allUsableAt(records, now)) {
            // 캐시에 실린 뒤 영업 정보 기한이 지났으므로 다시 읽는다
            records = null;
        }
        boolean cacheHit = (records != null);

        if (records == null) {
            GeoCalculator.BoundingBox box = geoCalculator.boundingBox(lat, lng, radiusMeters);
            CacheLoadResult loaded = loadFromDbOrUpstream(lat, lng, radiusMeters, mood, syncGridKey, box, now);
            records = loaded.records();
            cacheHit = loaded.dbHitWithoutUpstream();
            gridCandidatesCache.put(hotCacheKey, records);
        }

        double minRating = relaxQuality ? 3.6 : 3.8;
        int minRatingCount = relaxQuality ? 10 : 30;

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

        log.debug("candidates grid={} radius={} loaded={} droppedQuality={} droppedDistance={} droppedPhoto={} droppedClosed={} passed={}",
                syncGridKey, radiusMeters, records.size(),
                droppedQuality, droppedDistance, droppedPhoto, droppedClosed, passed.size());

        passed.sort(Comparator.comparingDouble(ScoredCandidate::score).reversed());
        List<CandidateItemDto> items = passed.stream()
                .map(ScoredCandidate::dto)
                .limit(25)
                .toList();

        long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        String dataMode = googlePlacesClient.isConfigured() ? "live" : "mock";

        return new CandidateResponse(
                dataMode,
                cacheHit,
                elapsedMs,
                new CandidateResponse.QueryContext(lat, lng, radiusMeters, mood.getId()),
                items
        );
    }

    private CacheLoadResult loadFromDbOrUpstream(
            double lat,
            double lng,
            int radiusMeters,
            FoodMood mood,
            String syncGridKey,
            GeoCalculator.BoundingBox box,
            Instant now
    ) {
        boolean dbHitWithoutUpstream = true;

        if (googlePlacesClient.isConfigured() && !isGridSynced(syncGridKey, now)) {
            // 같은 격자의 첫 조회가 겹치면 하나만 Google 을 호출하고 나머지는 저장된 결과를 읽는다
            synchronized (syncLocks[Math.floorMod(syncGridKey.hashCode(), SYNC_LOCK_COUNT)]) {
                if (!isGridSynced(syncGridKey, now)) {
                    dbHitWithoutUpstream = false;
                    syncFromUpstream(lat, lng, radiusMeters, mood, syncGridKey, now);
                }
            }
        }

        List<RestaurantEntity> entities = (mood == FoodMood.ALL)
                ? restaurantRepository.findWithinBoundingBox(box.minLat(), box.maxLat(), box.minLng(), box.maxLng())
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

        log.debug("loaded grid={} radius={} rows={} droppedStale={}",
                syncGridKey, radiusMeters, entities.size(), entities.size() - snapshots.size());

        return new CacheLoadResult(snapshots, dbHitWithoutUpstream);
    }

    private boolean isGridSynced(String syncGridKey, Instant now) {
        return syncedGridCellRepository.findById(syncGridKey)
                .map(cell -> cell.isValidAt(now))
                .orElse(false);
    }

    private void syncFromUpstream(
            double lat, double lng, int radiusMeters, FoodMood mood, String syncGridKey, Instant now
    ) {
        int syncRadius = Math.max(radiusMeters, 1200);
        GeoCalculator.BoundingBox syncBox = geoCalculator.boundingBox(lat, lng, syncRadius);
        var upstreamPlaces = googlePlacesClient.fetchPlaces(lat, lng, syncRadius, mood, syncBox, now);
        Instant validUntil = syncValidUntil(now);

        // 카테고리가 다른 검색이 같은 식당을 동시에 새로 저장하면 기본 키가 충돌하므로 저장은 하나씩 한다
        synchronized (upsertLock) {
            transactionTemplate.executeWithoutResult(status -> {
                upsertPlaces(upstreamPlaces, mood, now, validUntil);
                markGridSynced(syncGridKey, now, validUntil);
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
                // 전체 검색은 장르 단서가 적으므로 카테고리 검색이 정한 값을 덮어쓰지 않는다
                boolean keepCategory = mood == FoodMood.ALL && !entity.getMoods().isEmpty();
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
                entity.addMood(mood.getId());
            }
        }
    }

    private void markGridSynced(String syncGridKey, Instant now, Instant expiresAt) {
        syncedGridCellRepository.findById(syncGridKey).ifPresentOrElse(
                cell -> cell.refresh(now, expiresAt),
                () -> syncedGridCellRepository.save(new SyncedGridCellEntity(syncGridKey, now, expiresAt))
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

    private record CacheLoadResult(List<CachedRestaurantRecord> records, boolean dbHitWithoutUpstream) {
    }

    private record ScoredCandidate(CandidateItemDto dto, double score) {
    }
}
