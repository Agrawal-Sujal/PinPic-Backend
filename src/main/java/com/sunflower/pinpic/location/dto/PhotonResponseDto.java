package com.sunflower.pinpic.location.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PhotonResponseDto {
    private String type;
    private List<Feature> features;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Feature {
        private String type;
        private Properties properties;
        private Geometry geometry;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Properties {
        @JsonProperty("osm_type")
        private String osmType;

        @JsonProperty("osm_id")
        private Long osmId;

        private String type;
        private String name;
        private String street;
        private String locality;
        private String district;
        private String city;
        private String county;
        private String state;
        private String country;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Geometry {
        private String type;
        /** GeoJSON coordinate order: [longitude, latitude] */
        private List<Double> coordinates;
    }
}
