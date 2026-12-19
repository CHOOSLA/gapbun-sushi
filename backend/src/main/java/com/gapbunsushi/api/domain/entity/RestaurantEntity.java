package com.gapbunsushi.api.domain.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(
        name = "restaurants",
        indexes = {
                @Index(name = "idx_restaurants_lat_lng", columnList = "lat, lng"),
                @Index(name = "idx_restaurants_category", columnList = "category")
        }
)
public class RestaurantEntity {

    @Id
    @Column(name = "place_id", nullable = false, length = 128)
    private String placeId;

    @Column(name = "name_ko", nullable = false, length = 200)
    private String nameKo;

    @Column(name = "name_local", nullable = false, length = 200)
    private String nameLocal;

    @Column(name = "category", nullable = false, length = 32)
    private String category;

    @Column(name = "lat", nullable = false)
    private double lat;

    @Column(name = "lng", nullable = false)
    private double lng;

    @Column(name = "rating", nullable = false)
    private double rating;

    @Column(name = "user_rating_count", nullable = false)
    private int userRatingCount;

    @Column(name = "price_label", length = 64)
    private String priceLabel;

    @Column(name = "short_address", nullable = false, length = 300)
    private String shortAddress;

    @Column(name = "photo_refs_json", nullable = false, columnDefinition = "TEXT")
    private String photoRefsJson;

    @Column(name = "opening_periods_json", nullable = false, columnDefinition = "TEXT")
    private String openingPeriodsJson;

    @Column(name = "last_known_open_now")
    private Boolean lastKnownOpenNow;

    // 수집일부터 7일간의 날짜별 영업 구간. 빈 배열은 7일 내내 휴무, null 은 Google 이 제공하지 않은 경우다.
    @Column(name = "dated_periods_json", columnDefinition = "TEXT")
    private String datedPeriodsJson;

    // 영업 정보를 믿을 수 있는 기한. 시드 식당은 null 이다.
    @Column(name = "hours_valid_until")
    private Instant hoursValidUntil;

    @Column(name = "last_synced_at", nullable = false)
    private Instant lastSyncedAt;

    // 이 식당을 돌려준 카테고리 검색 목록 (all 제외). 여러 카테고리 덱에 함께 나오게 한다.
    @ElementCollection
    @CollectionTable(name = "restaurant_moods", joinColumns = @JoinColumn(name = "place_id"))
    @Column(name = "mood", nullable = false, length = 32)
    private Set<String> moods = new HashSet<>();

    protected RestaurantEntity() {
    }

    public RestaurantEntity(
            String placeId,
            String nameKo,
            String nameLocal,
            String category,
            double lat,
            double lng,
            double rating,
            int userRatingCount,
            String priceLabel,
            String shortAddress,
            String photoRefsJson,
            String openingPeriodsJson,
            Boolean lastKnownOpenNow,
            Instant lastSyncedAt
    ) {
        this.placeId = placeId;
        this.nameKo = nameKo;
        this.nameLocal = nameLocal;
        this.category = category;
        this.lat = lat;
        this.lng = lng;
        this.rating = rating;
        this.userRatingCount = userRatingCount;
        this.priceLabel = priceLabel;
        this.shortAddress = shortAddress;
        this.photoRefsJson = photoRefsJson;
        this.openingPeriodsJson = openingPeriodsJson;
        this.lastKnownOpenNow = lastKnownOpenNow;
        this.lastSyncedAt = lastSyncedAt;
    }

    public String getPlaceId() {
        return placeId;
    }

    public String getNameKo() {
        return nameKo;
    }

    public String getNameLocal() {
        return nameLocal;
    }

    public String getCategory() {
        return category;
    }

    public double getLat() {
        return lat;
    }

    public double getLng() {
        return lng;
    }

    public double getRating() {
        return rating;
    }

    public int getUserRatingCount() {
        return userRatingCount;
    }

    public String getPriceLabel() {
        return priceLabel;
    }

    public String getShortAddress() {
        return shortAddress;
    }

    public String getPhotoRefsJson() {
        return photoRefsJson;
    }

    public String getOpeningPeriodsJson() {
        return openingPeriodsJson;
    }

    public Boolean getLastKnownOpenNow() {
        return lastKnownOpenNow;
    }

    public String getDatedPeriodsJson() {
        return datedPeriodsJson;
    }

    public Instant getHoursValidUntil() {
        return hoursValidUntil;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }

    public Set<String> getMoods() {
        return Collections.unmodifiableSet(moods);
    }

    public void addMood(String mood) {
        moods.add(mood);
    }

    public void removeMood(String mood) {
        moods.remove(mood);
    }

    public void updateCurrentHours(String datedPeriodsJson, Instant hoursValidUntil) {
        this.datedPeriodsJson = datedPeriodsJson;
        this.hoursValidUntil = hoursValidUntil;
    }

    public void updateFromUpstream(
            String nameKo,
            String nameLocal,
            String category,
            double lat,
            double lng,
            double rating,
            int userRatingCount,
            String priceLabel,
            String shortAddress,
            String photoRefsJson,
            String openingPeriodsJson,
            Boolean lastKnownOpenNow,
            Instant lastSyncedAt
    ) {
        this.nameKo = nameKo;
        this.nameLocal = nameLocal;
        this.category = category;
        this.lat = lat;
        this.lng = lng;
        this.rating = rating;
        this.userRatingCount = userRatingCount;
        this.priceLabel = priceLabel;
        this.shortAddress = shortAddress;
        this.photoRefsJson = photoRefsJson;
        this.openingPeriodsJson = openingPeriodsJson;
        this.lastKnownOpenNow = lastKnownOpenNow;
        this.lastSyncedAt = lastSyncedAt;
    }
}
