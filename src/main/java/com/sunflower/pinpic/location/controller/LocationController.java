package com.sunflower.pinpic.location.controller;

import com.sunflower.pinpic.location.dto.LocationSuggestionDto;
import com.sunflower.pinpic.location.service.LocationSearchService;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/locations")
@RequiredArgsConstructor
@Validated
public class LocationController {

    private final LocationSearchService locationSearchService;

    @GetMapping("/search")
    public ResponseEntity<List<LocationSuggestionDto>> searchLocations(
            @RequestParam("query") @Size(max = 200, message = "Query must be at most 200 characters") String query,
            @RequestParam(value = "limit", defaultValue = "6") int limit
    ) {
        return ResponseEntity.ok(locationSearchService.searchLocations(query, limit));
    }
}
