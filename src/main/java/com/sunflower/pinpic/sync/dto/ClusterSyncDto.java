package com.sunflower.pinpic.sync.dto;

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
public class ClusterSyncDto {
    @Size(max = 64, message = "localId must be at most 64 characters")
    private String localId;
    private Long globalClusterId;
    private Location location;
    private Long thumbnailPhotoGlobalId;
    @Size(max = 64, message = "thumbnailPhotoLocalId must be at most 64 characters")
    private String thumbnailPhotoLocalId;
    private Integer photoCount;
    private Visibility visibility;
    private Integer publicPhotoCount;
    private Integer privatePhotoCount;
    private Boolean isDeleted;
    private Long revision;
}

