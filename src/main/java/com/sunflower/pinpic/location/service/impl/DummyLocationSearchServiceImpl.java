package com.sunflower.pinpic.location.service.impl;

import com.sunflower.pinpic.location.dto.LocationSuggestionDto;
import com.sunflower.pinpic.location.service.LocationSearchService;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class DummyLocationSearchServiceImpl implements LocationSearchService {

    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 10;

    private static final List<LocationSuggestionDto> DUMMY_LOCATIONS = List.of(
            LocationSuggestionDto.builder()
                    .id("loc-001").name("Taj Mahal").displayName("Taj Mahal, Agra, Uttar Pradesh, India")
                    .latitude(27.1751).longitude(78.0421).city("Agra").state("Uttar Pradesh").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-002").name("India Gate").displayName("India Gate, New Delhi, Delhi, India")
                    .latitude(28.6129).longitude(77.2295).city("New Delhi").state("Delhi").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-003").name("New Delhi").displayName("New Delhi, Delhi, India")
                    .latitude(28.6139).longitude(77.2090).city("New Delhi").state("Delhi").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-004").name("Mumbai").displayName("Mumbai, Maharashtra, India")
                    .latitude(19.0760).longitude(72.8777).city("Mumbai").state("Maharashtra").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-005").name("Marine Drive").displayName("Marine Drive, Mumbai, Maharashtra, India")
                    .latitude(18.9432).longitude(72.8235).city("Mumbai").state("Maharashtra").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-006").name("Gateway of India").displayName("Gateway of India, Mumbai, Maharashtra, India")
                    .latitude(18.9220).longitude(72.8347).city("Mumbai").state("Maharashtra").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-007").name("Bengaluru").displayName("Bengaluru, Karnataka, India")
                    .latitude(12.9716).longitude(77.5946).city("Bengaluru").state("Karnataka").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-008").name("Jaipur").displayName("Jaipur, Rajasthan, India")
                    .latitude(26.9124).longitude(75.7873).city("Jaipur").state("Rajasthan").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-009").name("Hawa Mahal").displayName("Hawa Mahal, Jaipur, Rajasthan, India")
                    .latitude(26.9239).longitude(75.8267).city("Jaipur").state("Rajasthan").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-010").name("Udaipur").displayName("Udaipur, Rajasthan, India")
                    .latitude(24.5854).longitude(73.7125).city("Udaipur").state("Rajasthan").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-011").name("Goa").displayName("Panaji, Goa, India")
                    .latitude(15.4909).longitude(73.8278).city("Panaji").state("Goa").country("India").type("state").build(),
            LocationSuggestionDto.builder()
                    .id("loc-012").name("Baga Beach").displayName("Baga Beach, Calangute, Goa, India")
                    .latitude(15.5553).longitude(73.7517).city("Calangute").state("Goa").country("India").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-013").name("Manali").displayName("Manali, Himachal Pradesh, India")
                    .latitude(32.2432).longitude(77.1892).city("Manali").state("Himachal Pradesh").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-014").name("Shimla").displayName("Shimla, Himachal Pradesh, India")
                    .latitude(31.1048).longitude(77.1734).city("Shimla").state("Himachal Pradesh").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-015").name("Leh").displayName("Leh, Ladakh, India")
                    .latitude(34.1526).longitude(77.5771).city("Leh").state("Ladakh").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-016").name("Varanasi").displayName("Varanasi, Uttar Pradesh, India")
                    .latitude(25.3176).longitude(82.9739).city("Varanasi").state("Uttar Pradesh").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-017").name("Kolkata").displayName("Kolkata, West Bengal, India")
                    .latitude(22.5726).longitude(88.3639).city("Kolkata").state("West Bengal").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-018").name("Hyderabad").displayName("Hyderabad, Telangana, India")
                    .latitude(17.3850).longitude(78.4867).city("Hyderabad").state("Telangana").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-019").name("Chennai").displayName("Chennai, Tamil Nadu, India")
                    .latitude(13.0827).longitude(80.2707).city("Chennai").state("Tamil Nadu").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-020").name("Munnar").displayName("Munnar, Kerala, India")
                    .latitude(10.0889).longitude(77.0595).city("Munnar").state("Kerala").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-021").name("Kochi").displayName("Kochi, Kerala, India")
                    .latitude(9.9312).longitude(76.2673).city("Kochi").state("Kerala").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-022").name("Agra").displayName("Agra, Uttar Pradesh, India")
                    .latitude(27.1767).longitude(78.0081).city("Agra").state("Uttar Pradesh").country("India").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-023").name("New York City").displayName("New York City, New York, United States")
                    .latitude(40.7128).longitude(-74.0060).city("New York").state("New York").country("United States").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-024").name("Times Square").displayName("Times Square, Manhattan, New York, United States")
                    .latitude(40.7580).longitude(-73.9855).city("New York").state("New York").country("United States").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-025").name("San Francisco").displayName("San Francisco, California, United States")
                    .latitude(37.7749).longitude(-122.4194).city("San Francisco").state("California").country("United States").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-026").name("London").displayName("London, England, United Kingdom")
                    .latitude(51.5072).longitude(-0.1276).city("London").state("England").country("United Kingdom").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-027").name("Paris").displayName("Paris, Île-de-France, France")
                    .latitude(48.8566).longitude(2.3522).city("Paris").state("Île-de-France").country("France").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-028").name("Eiffel Tower").displayName("Eiffel Tower, Paris, France")
                    .latitude(48.8584).longitude(2.2945).city("Paris").state("Île-de-France").country("France").type("landmark").build(),
            LocationSuggestionDto.builder()
                    .id("loc-029").name("Tokyo").displayName("Tokyo, Kanto, Japan")
                    .latitude(35.6762).longitude(139.6503).city("Tokyo").state("Kanto").country("Japan").type("city").build(),
            LocationSuggestionDto.builder()
                    .id("loc-030").name("Singapore").displayName("Singapore, Central Region, Singapore")
                    .latitude(1.3521).longitude(103.8198).city("Singapore").state("Central Region").country("Singapore").type("city").build()
    );

    @Override
    public List<LocationSuggestionDto> searchLocations(String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }

        String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
        int boundedLimit = Math.max(MIN_LIMIT, Math.min(limit, MAX_LIMIT));

        return DUMMY_LOCATIONS.stream()
                .map(location -> new ScoredLocation(location, scoreMatch(location, normalizedQuery)))
                .filter(scored -> scored.score() > 0)
                .sorted(Comparator.comparingInt(ScoredLocation::score).reversed()
                        .thenComparing(scored -> scored.location().getName()))
                .limit(boundedLimit)
                .map(ScoredLocation::location)
                .toList();
    }

    private int scoreMatch(LocationSuggestionDto location, String query) {
        String name = lower(location.getName());
        String city = lower(location.getCity());
        String state = lower(location.getState());
        String country = lower(location.getCountry());
        String displayName = lower(location.getDisplayName());

        if (name.startsWith(query)) {
            return 100;
        }
        if (city.startsWith(query)) {
            return 85;
        }
        if (name.contains(query)) {
            return 70;
        }
        if (state.startsWith(query) || country.startsWith(query)) {
            return 55;
        }
        if (displayName.contains(query)) {
            return 40;
        }
        return 0;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private record ScoredLocation(LocationSuggestionDto location, int score) {}
}
