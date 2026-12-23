package com.sunflower.pinpic.sync.dto;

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
public class PhotoSyncDto {
    private String localId;
    private Long globalPhotoId;
    private Long globalClusterId;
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
    private Boolean clearLocation;
    private Boolean clearCluster;
    private Visibility visibility;
    private Long size;
    private Long previewSize;
    private Long thumbnailSize;
    private Boolean isDeleted;
    private Long revision;
}

