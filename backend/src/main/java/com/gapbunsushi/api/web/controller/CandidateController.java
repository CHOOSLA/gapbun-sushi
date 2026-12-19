package com.gapbunsushi.api.web.controller;

import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.WalkingRadiusStep;
import com.gapbunsushi.api.domain.service.CandidateService;
import com.gapbunsushi.api.web.dto.CandidateResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/candidates")
public class CandidateController {

    private final CandidateService candidateService;

    public CandidateController(CandidateService candidateService) {
        this.candidateService = candidateService;
    }

    @GetMapping
    public CandidateResponse getCandidates(
            @RequestParam("lat") double lat,
            @RequestParam("lng") double lng,
            @RequestParam(value = "radius", required = false) Integer radius,
            @RequestParam(value = "mood", required = false, defaultValue = "all") String mood,
            @RequestParam(value = "relaxQuality", required = false, defaultValue = "false") boolean relaxQuality,
            @RequestParam(value = "depth", required = false, defaultValue = "0") int depth
    ) {
        if (Double.isNaN(lat) || lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("lat must be between -90 and 90");
        }
        if (Double.isNaN(lng) || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("lng must be between -180 and 180");
        }
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be 0 or greater");
        }
        int validatedRadius = WalkingRadiusStep.validateMeters(radius);
        FoodMood validatedMood = FoodMood.fromQueryParam(mood);

        return candidateService.findCandidates(lat, lng, validatedRadius, validatedMood, relaxQuality, depth);
    }
}
