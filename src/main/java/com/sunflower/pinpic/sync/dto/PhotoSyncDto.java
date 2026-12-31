package com.sunflower.pinpic.sync.dto;

import com.sunflower.pinpic.common.validation.ValidHttpUrl;
import com.sunflower.pinpic.photo.entity.Location;
import com.sunflower.pinpic.photo.entity.Visibility;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PhotoSyncDto {
    @Size(max = 64, message = "localId must be at most 64 characters")
    private String localId;
    private Long globalPhotoId;
    @Size(max = 64, message = "localClusterId must be at most 64 characters")
    private String localClusterId;
    private Long globalClusterId;
    @Size(max = 255, message = "name must be at most 255 characters")
    private String name;
    @Size(max = 1024, message = "photoUrl must be at most 1024 characters")
    @ValidHttpUrl(message = "photoUrl must use http or https scheme")
    private String photoUrl;
    @Size(max = 1024, message = "previewUrl must be at most 1024 characters")
    @ValidHttpUrl(message = "previewUrl must use http or https scheme")
    private String previewUrl;
    @Size(max = 1024, message = "thumbnailUrl must be at most 1024 characters")
    @ValidHttpUrl(message = "thumbnailUrl must use http or https scheme")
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

