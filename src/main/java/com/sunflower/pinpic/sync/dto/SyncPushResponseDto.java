package com.sunflower.pinpic.sync.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SyncPushResponseDto {
    private String status;
    private String message;
    private List<SyncIdMappingDto> clusterIdMappings;
    private List<SyncIdMappingDto> photoIdMappings;
    private List<SyncRejectionDto> rejectedClusters;
    private List<SyncRejectionDto> rejectedPhotos;
}
