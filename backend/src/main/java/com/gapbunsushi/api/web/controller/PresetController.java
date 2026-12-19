package com.gapbunsushi.api.web.controller;

import com.gapbunsushi.api.domain.model.HubPreset;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/presets")
public class PresetController {

    @GetMapping
    public Map<String, List<HubPreset>> getPresets() {
        return Map.of("presets", HubPreset.ALL_PRESETS);
    }
}
