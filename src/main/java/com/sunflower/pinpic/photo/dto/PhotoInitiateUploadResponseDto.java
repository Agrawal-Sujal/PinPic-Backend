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
    private String previewUrl;
    private String previewPresignedUrl;
    private String thumbnailUrl;
    private String thumbnailPresignedUrl;

    public PhotoInitiateUploadResponseDto(String photoUrl, String presignedUrl) {
        this.photoUrl = photoUrl;
        this.presignedUrl = presignedUrl;
    }
}
