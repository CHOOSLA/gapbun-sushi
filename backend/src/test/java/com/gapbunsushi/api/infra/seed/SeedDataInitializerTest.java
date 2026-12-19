package com.gapbunsushi.api.infra.seed;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.domain.service.GeoCalculator;
import com.gapbunsushi.api.domain.service.RestaurantJsonCodec;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

@DataJpaTest
class SeedDataInitializerTest {

    private static final Instant SYNCED_AT = Instant.parse("2026-12-19T03:00:00Z");
    private static final Instant VALID_UNTIL = Instant.parse("2026-12-25T15:00:00Z");

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private SyncedGridCellRepository syncedGridCellRepository;

    private SeedDataInitializer liveInitializer;
    private SeedDataInitializer seedModeInitializer;

    @BeforeEach
    void setUp() {
        liveInitializer = initializerWithKey("test-key");
        seedModeInitializer = initializerWithKey("");
        syncedGridCellRepository.save(new SyncedGridCellEntity("35690:139701:ramen", SYNCED_AT, VALID_UNTIL, true));
    }

    @Test
    void recollectsRestaurantsSavedWithoutDatedHoursOnLiveStartup() {
        saveRestaurant("ChIJ_seed_shinjuku", null);
        saveRestaurant("ChIJ_collected_by_old_version", null);
        saveRestaurant("ChIJ_current", VALID_UNTIL);

        liveInitializer.run(null);

        assertThat(restaurantRepository.findAll()).extracting(RestaurantEntity::getPlaceId)
                .containsExactly("ChIJ_current");
        assertThat(syncedGridCellRepository.count()).isZero();
    }

    @Test
    void clearsSyncRecordsThatHaveNoRestaurantLeft() {
        saveRestaurant("ChIJ_seed_shinjuku", null);

        liveInitializer.run(null);

        assertThat(restaurantRepository.count()).isZero();
        assertThat(syncedGridCellRepository.count()).isZero();
    }

    @Test
    void keepsCurrentCollectionOnLiveStartup() {
        saveRestaurant("ChIJ_current", VALID_UNTIL);

        liveInitializer.run(null);

        assertThat(restaurantRepository.count()).isEqualTo(1);
        assertThat(syncedGridCellRepository.count()).isEqualTo(1);
    }

    @Test
    void fillsInHubsMissingFromASeedOnlyDatabase() {
        saveRestaurant("ChIJ_seed_shinjuku_fuunji", null);

        seedModeInitializer.run(null);

        assertThat(restaurantRepository.findAll()).extracting(RestaurantEntity::getPlaceId)
                .contains("ChIJ_seed_shinjuku_fuunji", "ChIJ_seed_shibuya_ichiran", "ChIJ_seed_tenjin_shinshin");
    }

    @ParameterizedTest
    @CsvSource({"35.6896, 139.7006", "33.5913, 130.3986"})
    void mainHubOfEachCityHasASeedForEveryMood(double lat, double lng) {
        seedModeInitializer.run(null);

        var geo = new GeoCalculator();
        assertThat(restaurantRepository.findAll())
                .filteredOn(seed -> geo.distanceMeters(lat, lng, seed.getLat(), seed.getLng()) <= 800)
                .extracting(RestaurantEntity::getCategory)
                .containsAll(Arrays.stream(FoodMood.values())
                        .filter(mood -> mood != FoodMood.ALL && mood != FoodMood.OTHER)
                        .map(FoodMood::getId)
                        .toList());
    }

    @Test
    void doesNotMixSeedsIntoCollectedRestaurants() {
        saveRestaurant("ChIJ_current", VALID_UNTIL);

        seedModeInitializer.run(null);

        assertThat(restaurantRepository.count()).isEqualTo(1);
    }

    private SeedDataInitializer initializerWithKey(String apiKey) {
        return new SeedDataInitializer(
                restaurantRepository, syncedGridCellRepository, new RestaurantJsonCodec(new ObjectMapper()), apiKey
        );
    }

    private void saveRestaurant(String placeId, Instant hoursValidUntil) {
        RestaurantEntity restaurant = new RestaurantEntity(
                placeId, "식당", "食堂", "ramen", 35.6896, 139.7006, 4.2, 120,
                null, "Shinjuku", "[\"places/p/photos/1\"]", "[]", null, SYNCED_AT
        );
        restaurant.updateCurrentHours(hoursValidUntil == null ? null : "[]", hoursValidUntil);
        restaurantRepository.save(restaurant);
    }
}
