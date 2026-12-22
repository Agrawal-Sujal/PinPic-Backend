package com.sunflower.pinpic.location.service;

import com.sunflower.pinpic.location.dto.LocationSuggestionDto;

import java.util.List;

public interface LocationSearchService {
    List<LocationSuggestionDto> searchLocations(String query, int limit);
}
