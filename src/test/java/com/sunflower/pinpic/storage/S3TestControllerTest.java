package com.sunflower.pinpic.storage;

import com.sunflower.pinpic.common.dto.ErrorResponseDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class S3TestControllerTest {

    @Mock
    private S3Service s3Service;

    @InjectMocks
    private S3TestController controller;

    @Test
    void controllerIsScopedToDebugProfile() {
        Profile profile = S3TestController.class.getAnnotation(Profile.class);
        assertNotNull(profile, "S3TestController must be gated with @Profile(\"debug\")");
        assertArrayEquals(new String[]{"debug"}, profile.value());
    }

    @Test
    void getUploadPresignedUrl_rejectsTraversalAndBlankKeys() {
        ResponseEntity<?> traversal = controller.getUploadPresignedUrl("../secret");
        ResponseEntity<?> absolute = controller.getUploadPresignedUrl("/root/key");
        ResponseEntity<?> blank = controller.getUploadPresignedUrl("   ");

        assertEquals(HttpStatus.BAD_REQUEST, traversal.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, absolute.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, blank.getStatusCode());
        verifyNoInteractions(s3Service);
    }

    @Test
    void getObjectMetadata_sanitizesInternalErrors() {
        when(s3Service.getObjectMetadata("photos/1.jpg")).thenThrow(new RuntimeException("secret bucket error"));

        ResponseEntity<?> response = controller.getObjectMetadata("photos/1.jpg");

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertInstanceOf(ErrorResponseDto.class, response.getBody());
        assertFalse(((ErrorResponseDto) response.getBody()).getError().contains("secret bucket error"));
    }
}
