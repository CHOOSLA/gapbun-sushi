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
    private final TokyoOpeningHoursEvaluator openingHoursEvaluator;
    private final RestaurantJsonCodec jsonCodec;
    private final Cache<String, List<CachedRestaurantRecord>> gridCandidatesCache;
    private final TransactionTemplate transactionTemplate;
    private final long gridTtlDays;
    private final Clock clock;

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
            @Value("${app.places.grid-ttl-days:7}") long gridTtlDays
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
        this.clock = Clock.systemUTC();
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
            var opening = openingHoursEvaluator.evaluate(
                    record.openingPeriods(), record.lastKnownOpenNow(), now
            );
            if (!opening.isOpenNow()) {
                droppedClosed++;
                continue;
            }

            List<String> proxyPhotos = record.photoRefs().stream()
                    .limit(3)
                    .map(ref -> "/api/v1/photos?ref=" + URLEncoder.encode(ref, StandardCharsets.UTF_8) + "&w=720")
                    .toList();

            FoodMood categoryEnum = resolveCategoryEnum(record.category());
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

        if (googlePlacesClient.isConfigured()) {
            boolean gridSynced = syncedGridCellRepository.findById(syncGridKey)
                    .map(cell -> cell.isValidAt(now))
                    .orElse(false);

            if (!gridSynced) {
                dbHitWithoutUpstream = false;
                int syncRadius = Math.max(radiusMeters, 1200);
                GeoCalculator.BoundingBox syncBox = geoCalculator.boundingBox(lat, lng, syncRadius);
                var upstreamPlaces = googlePlacesClient.fetchPlaces(lat, lng, syncRadius, mood, syncBox);

                transactionTemplate.executeWithoutResult(status -> {
                    upsertPlaces(upstreamPlaces, now);
                    markGridSynced(syncGridKey, now);
                });
                gridCandidatesCache.invalidateAll();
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
                        e.getLastKnownOpenNow()
                ))
                .toList();

        return new CacheLoadResult(snapshots, dbHitWithoutUpstream);
    }

    private void upsertPlaces(List<GooglePlacesClient.NormalizedUpstreamPlace> places, Instant now) {
        for (var p : places) {
            String photosJson = jsonCodec.writePhotoRefs(p.photoRefs());
            String periodsJson = jsonCodec.writeOpeningPeriods(p.openingPeriods());
            restaurantRepository.findById(p.placeId()).ifPresentOrElse(
                    existing -> existing.updateFromUpstream(
                            p.nameKo(), p.nameLocal(), p.category(),
                            p.lat(), p.lng(), p.rating(), p.userRatingCount(),
                            p.priceLabel(), p.shortAddress(), photosJson, periodsJson,
                            p.openNowSnapshot(), now
                    ),
                    () -> restaurantRepository.save(new RestaurantEntity(
                            p.placeId(), p.nameKo(), p.nameLocal(), p.category(),
                            p.lat(), p.lng(), p.rating(), p.userRatingCount(),
                            p.priceLabel(), p.shortAddress(), photosJson, periodsJson,
                            p.openNowSnapshot(), now
                    ))
            );
        }
    }

    private void markGridSynced(String syncGridKey, Instant now) {
        Instant expiresAt = now.plus(Duration.ofDays(gridTtlDays));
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
