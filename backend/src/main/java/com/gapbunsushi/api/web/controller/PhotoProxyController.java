package com.gapbunsushi.api.web.controller;

import com.gapbunsushi.api.infra.google.GooglePlacesClient;
import com.github.benmanes.caffeine.cache.Cache;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/photos")
public class PhotoProxyController {

    private static final Pattern GOOGLE_PHOTO_REF_PATTERN =
            Pattern.compile("^places/[A-Za-z0-9_-]+/photos/[A-Za-z0-9_-]+$");
    private static final Pattern MOCK_PHOTO_REF_PATTERN =
            Pattern.compile("^mock/(ramen|sushi|tonkatsu|yakiniku|donburi|izakaya|hotpot|western|asian|cafe)/[1-3]$");

    private static final Map<String, String> CURATED_MOCK_PHOTOS = Map.ofEntries(
            Map.entry("mock/ramen/1", "https://images.unsplash.com/photo-1569718212165-3a8278d5f624?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/ramen/2", "https://images.unsplash.com/photo-1557872943-16a5ac26437e?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/ramen/3", "https://images.unsplash.com/photo-1617093727343-374698b1b08d?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/sushi/1", "https://images.unsplash.com/photo-1579871494447-9811cf80d66c?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/sushi/2", "https://images.unsplash.com/photo-1553621042-f6e147245754?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/sushi/3", "https://images.unsplash.com/photo-1611143669185-af224c5e3252?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/tonkatsu/1", "https://images.unsplash.com/photo-1604908176997-125f25cc6f3d?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/tonkatsu/2", "https://images.unsplash.com/photo-1562967914-608f82629710?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/yakiniku/1", "https://images.unsplash.com/photo-1544025162-d76694265947?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/yakiniku/2", "https://images.unsplash.com/photo-1558030006-450675393462?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/donburi/1", "https://images.unsplash.com/photo-1512058564366-18510be2db19?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/donburi/2", "https://images.unsplash.com/photo-1546069901-ba9599a7e63c?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/izakaya/1", "https://images.unsplash.com/photo-1526318896980-cf78c088247c?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/izakaya/2", "https://images.unsplash.com/photo-1555939594-58d7cb561ad1?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/hotpot/1", "https://images.unsplash.com/photo-1583835746434-cf1534674b41?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/hotpot/2", "https://images.unsplash.com/photo-1588566565463-180a5b2090d2?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/western/1", "https://images.unsplash.com/photo-1551183053-bf91a1d81141?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/western/2", "https://images.unsplash.com/photo-1568901346375-23c9450c58cd?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/asian/1", "https://images.unsplash.com/photo-1534422298391-e4f8c172dddb?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/asian/2", "https://images.unsplash.com/photo-1563245372-f21724e3856d?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/cafe/1", "https://images.unsplash.com/photo-1509042239860-f550ce710b93?auto=format&fit=crop&w=720&q=80"),
            Map.entry("mock/cafe/2", "https://images.unsplash.com/photo-1578985545062-69928b1d9587?auto=format&fit=crop&w=720&q=80")
    );

    private final GooglePlacesClient googlePlacesClient;
    private final Cache<String, String> photoUriCache;

    public PhotoProxyController(
            GooglePlacesClient googlePlacesClient,
            Cache<String, String> photoUriCache
    ) {
        this.googlePlacesClient = googlePlacesClient;
        this.photoUriCache = photoUriCache;
    }

    @GetMapping
    public ResponseEntity<Void> getPhoto(
            @RequestParam("ref") String ref,
            @RequestParam(value = "w", required = false, defaultValue = "720") int widthPx
    ) {
        if (widthPx < 320 || widthPx > 1080) {
            throw new IllegalArgumentException("w must be between 320 and 1080");
        }
        if (ref == null) {
            throw new IllegalArgumentException("ref is required");
        }

        if (MOCK_PHOTO_REF_PATTERN.matcher(ref).matches()) {
            String mockUrl = CURATED_MOCK_PHOTOS.getOrDefault(
                    ref,
                    "https://images.unsplash.com/photo-1569718212165-3a8278d5f624?auto=format&fit=crop&w=720&q=80"
            );
            return buildCachedRedirect(mockUrl);
        }

        if (!GOOGLE_PHOTO_REF_PATTERN.matcher(ref).matches()) {
            throw new IllegalArgumentException("Invalid photo ref format");
        }

        String cacheKey = ref + ":" + widthPx;
        String resolvedUri = photoUriCache.get(cacheKey, k -> googlePlacesClient.resolvePhotoUri(ref, widthPx));
        return buildCachedRedirect(resolvedUri);
    }

    private ResponseEntity<Void> buildCachedRedirect(String targetUri) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(targetUri).toString())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(24)).cachePublic())
                .build();
    }
}
