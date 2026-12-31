package com.sunflower.pinpic.sync.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SyncPushRequestDto {
    @Size(max = 64, message = "deviceId must be at most 64 characters")
    private String deviceId;

    @Valid
    private List<ClusterSyncDto> clusters;

    @Valid
    private List<PhotoSyncDto> photos;
}
