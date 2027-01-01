package com.sunflower.pinpic.sync.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sunflower.pinpic.photo.entity.Location;
import com.sunflower.pinpic.photo.entity.Visibility;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PhotoDeltaDto {
    private Long photoId;
    private Long revision;
    private Boolean isEcho;
    private Boolean isDeleted;
    private Long clusterId;
    private String name;
    private String photoUrl;
    private String previewUrl;
    private String thumbnailUrl;
    private String takenAt;
    private String editedAt;
    private Location location;
    private Boolean isLocationEdited;
    private Boolean isDateEdited;
    private Double originalLatitude;
    private Double originalLongitude;
    private String originalLocationName;
    private String originalTakenAt;
    private Visibility visibility;
    private Long size;
    private Long previewSize;
    private Long thumbnailSize;
    private Boolean clusterCleared;
    private Boolean locationCleared;
    private Boolean originalLocationCleared;
    private Boolean originalTakenAtCleared;
}
