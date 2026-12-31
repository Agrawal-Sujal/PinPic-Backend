package com.sunflower.pinpic.location.service.impl;

import com.sunflower.pinpic.common.exception.ExternalServiceException;
import com.sunflower.pinpic.location.dto.LocationSuggestionDto;
import com.sunflower.pinpic.location.dto.PhotonResponseDto;
import com.sunflower.pinpic.location.service.LocationSearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Service
public class PhotonLocationSearchServiceImpl implements LocationSearchService {

    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 10;
    private static final String USER_AGENT = "PinPic-Backend/1.0";

    private final RestClient restClient;

    @Autowired
    public PhotonLocationSearchServiceImpl(
            @Value("${photon.api.base-url:https://photon.komoot.io}") String baseUrl
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
                .build();
    }

    PhotonLocationSearchServiceImpl(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public List<LocationSuggestionDto> searchLocations(String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }

        String trimmedQuery = query.trim();
        int boundedLimit = Math.max(MIN_LIMIT, Math.min(limit, MAX_LIMIT));

        PhotonResponseDto response;
        try {
            response = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/")
                            .queryParam("q", trimmedQuery)
                            .queryParam("limit", boundedLimit)
                            .build())
                    .retrieve()
                    .body(PhotonResponseDto.class);
        } catch (RestClientException ex) {
            log.warn("Failed to fetch location suggestions from Photon for query='{}': {}", trimmedQuery, ex.getMessage());
            throw new ExternalServiceException("Location search service is temporarily unavailable", ex);
        }

        if (response == null || response.getFeatures() == null || response.getFeatures().isEmpty()) {
            return List.of();
        }

        return response.getFeatures().stream()
                .map(this::toSuggestion)
                .filter(Objects::nonNull)
                .limit(boundedLimit)
                .toList();
    }

    private LocationSuggestionDto toSuggestion(PhotonResponseDto.Feature feature) {
        if (feature == null || feature.getGeometry() == null || feature.getGeometry().getCoordinates() == null) {
            return null;
        }

        List<Double> coords = feature.getGeometry().getCoordinates();
        if (coords.size() < 2 || coords.get(0) == null || coords.get(1) == null) {
            return null;
        }

        double longitude = coords.get(0);
        double latitude = coords.get(1);

        PhotonResponseDto.Properties props = feature.getProperties();
        if (props == null) {
            return null;
        }

        String name = firstNonBlank(props.getName(), props.getCity(), props.getStreet(), props.getState(), props.getCountry());
        if (name == null) {
            return null;
        }

        String id = buildId(props, latitude, longitude);
        String displayName = buildDisplayName(name, props);

        return LocationSuggestionDto.builder()
                .id(id)
                .name(name)
                .displayName(displayName)
                .latitude(latitude)
                .longitude(longitude)
                .city(props.getCity())
                .state(props.getState())
                .country(props.getCountry())
                .type(props.getType())
                .build();
    }

    private String buildId(PhotonResponseDto.Properties props, double latitude, double longitude) {
        if (props.getOsmType() != null && props.getOsmId() != null) {
            return props.getOsmType() + "-" + props.getOsmId();
        }
        return String.format("%s-%s", latitude, longitude);
    }

    private String buildDisplayName(String primaryName, PhotonResponseDto.Properties props) {
        Set<String> parts = new LinkedHashSet<>();
        addIfPresent(parts, primaryName);
        addIfPresent(parts, props.getStreet());
        addIfPresent(parts, props.getDistrict());
        addIfPresent(parts, props.getCity());
        addIfPresent(parts, props.getState());
        addIfPresent(parts, props.getCountry());
        return String.join(", ", parts);
    }

    private void addIfPresent(Set<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value.trim());
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
