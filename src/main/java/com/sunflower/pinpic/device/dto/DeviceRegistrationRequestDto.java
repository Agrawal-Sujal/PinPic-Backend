package com.sunflower.pinpic.device.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DeviceRegistrationRequestDto {
    @Size(max = 64, message = "deviceId must be at most 64 characters")
    private String deviceId;
    @Size(max = 255, message = "device must be at most 255 characters")
    private String device;
    private Long userId;
    @Size(max = 255, message = "lastAckCursor must be at most 255 characters")
    private String lastAckCursor;
}
