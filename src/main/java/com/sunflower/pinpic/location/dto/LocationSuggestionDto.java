package com.sunflower.pinpic.location.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LocationSuggestionDto {
    private String id;
    private String name;
    private String displayName;
    private Double latitude;
    private Double longitude;
    private String city;
    private String state;
    private String country;
    private String type;
}
