package com.sunflower.pinpic.photo.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PhotoInitiateUploadResponseDto {
    private String photoUrl;
    private String presignedUrl;
}
