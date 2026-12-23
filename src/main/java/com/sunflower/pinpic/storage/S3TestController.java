package com.sunflower.pinpic.storage;

import com.sunflower.pinpic.common.dto.ErrorResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@Profile("debug")
@RequestMapping("/api/s3")
@Slf4j
public class S3TestController {

    @Autowired
    private S3Service s3Service;

    @GetMapping("/presigned-url-upload")
    public ResponseEntity<?> getUploadPresignedUrl(@RequestParam String objectKey) {
        if (isInvalidObjectKey(objectKey)) {
            return ResponseEntity.badRequest().body(new ErrorResponseDto("Invalid objectKey"));
        }
        try {
            String url = s3Service.getUploadPresignedUrl(objectKey);
            return ResponseEntity.ok(url);
        } catch (Exception e) {
            log.error("Error generating upload presigned URL for key={}", objectKey, e);
            return ResponseEntity.internalServerError()
                    .body(new ErrorResponseDto("Error generating upload presigned URL"));
        }
    }

    @GetMapping("/metadata")
    public ResponseEntity<?> getObjectMetadata(@RequestParam String objectKey) {
        if (isInvalidObjectKey(objectKey)) {
            return ResponseEntity.badRequest().body(new ErrorResponseDto("Invalid objectKey"));
        }
        try {
            Map<String, Object> metadata = s3Service.getObjectMetadata(objectKey);
            return ResponseEntity.ok(metadata);
        } catch (Exception e) {
            log.error("Error retrieving S3 metadata for key={}", objectKey, e);
            return ResponseEntity.internalServerError()
                    .body(new ErrorResponseDto("Error retrieving metadata"));
        }
    }

    private boolean isInvalidObjectKey(String objectKey) {
        return objectKey == null || objectKey.isBlank() || objectKey.startsWith("/") || objectKey.contains("..");
    }
}
