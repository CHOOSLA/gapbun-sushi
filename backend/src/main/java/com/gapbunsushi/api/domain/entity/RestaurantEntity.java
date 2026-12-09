package com.gapbunsushi.api.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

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

    @Column(name = "last_synced_at", nullable = false)
    private Instant lastSyncedAt;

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

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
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
