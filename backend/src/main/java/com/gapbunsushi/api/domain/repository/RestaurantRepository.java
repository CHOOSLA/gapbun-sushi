package com.gapbunsushi.api.domain.repository;

import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RestaurantRepository extends JpaRepository<RestaurantEntity, String> {

    @Query("""
            SELECT r FROM RestaurantEntity r
            WHERE r.lat BETWEEN :minLat AND :maxLat
              AND r.lng BETWEEN :minLng AND :maxLng
              AND r.category <> :cafeCategory
            """)
    List<RestaurantEntity> findMealPlacesWithinBoundingBox(
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLng") double minLng,
            @Param("maxLng") double maxLng,
            @Param("cafeCategory") String cafeCategory
    );

    @Query("""
            SELECT r FROM RestaurantEntity r
            WHERE r.lat BETWEEN :minLat AND :maxLat
              AND r.lng BETWEEN :minLng AND :maxLng
              AND (r.category = :category OR :category MEMBER OF r.moods)
            """)
    List<RestaurantEntity> findWithinBoundingBoxAndCategory(
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLng") double minLng,
            @Param("maxLng") double maxLng,
            @Param("category") String category
    );

    long countByPlaceIdStartingWith(String prefix);

    long deleteByPlaceIdStartingWith(String prefix);

    long deleteByHoursValidUntilIsNull();
}
