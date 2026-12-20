package com.sunflower.pinpic.sync.service;

import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.storage.S3Service;
import com.sunflower.pinpic.sync.dto.*;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SyncServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private PhotoRepository photoRepository;

    @Mock
    private S3Service s3Service;

    @Mock
    private jakarta.persistence.EntityManager entityManager;

    @Mock
    private com.sunflower.pinpic.device.repository.DeviceRepository deviceRepository;

    @InjectMocks
    private SyncService syncService;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(123L)
                .email("test@example.com")
                .build();
    }

    @Test
    void testPullDeltas_UserNotFoundThrowsException() {
        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () ->
                syncService.pullDeltas("unknown@example.com", "device-1", 0L, 20)
        );
    }

    @Test
    void testPullDeltas_DistinguishesEchoAndExternalChanges() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        // Photo 1: Modified by device-A (Echo for device-A)
        Photo photo1 = Photo.builder()
                .photoId(1L)
                .userId(123L)
                .name("local.jpg")
                .revision(101L)
                .lastModifiedDeviceId("device-A")
                .build();

        // Photo 2: Modified by device-B (External for device-A)
        Photo photo2 = Photo.builder()
                .photoId(2L)
                .userId(123L)
                .name("cloud.jpg")
                .s3Key("123/cloud.jpg")
                .revision(102L)
                .lastModifiedDeviceId("device-B")
                .build();

        when(photoRepository.findByUserIdAndRevisionGreaterThanOrderByRevisionAsc(
                eq(123L), eq(100L), any(PageRequest.class)
        )).thenReturn(List.of(photo1, photo2));

        when(clusterRepository.findByUserIdAndRevisionGreaterThanOrderByRevisionAsc(
                eq(123L), eq(100L), any(PageRequest.class)
        )).thenReturn(List.of());

        when(s3Service.getDownloadPresignedUrl("123/cloud.jpg"))
                .thenReturn("https://s3.amazonaws.com/presigned-photo-2");

        var response = syncService.pullDeltas("test@example.com", "device-A", 100L, 50);

        assertNotNull(response);
        assertEquals(102L, response.getNextCursor());
        assertEquals(2, response.getPhotos().size());

        // First item is an ECHO from device-A
        var p1 = response.getPhotos().get(0);
        assertEquals(1L, p1.getPhotoId());
        assertTrue(p1.getIsEcho());
        assertNull(p1.getDownloadUrl(), "Echoes must not include heavy download URLs");

        // Second item is an EXTERNAL change from device-B
        var p2 = response.getPhotos().get(1);
        assertEquals(2L, p2.getPhotoId());
        assertFalse(p2.getIsEcho());
        assertEquals("https://s3.amazonaws.com/presigned-photo-2", p2.getDownloadUrl());
        assertEquals("cloud.jpg", p2.getName());
    }

    @Test
    void testPushMutations_SavesClustersAndPhotosWithDeviceId() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        var clusterDto = com.sunflower.pinpic.sync.dto.ClusterSyncDto.builder()
                .globalClusterId(10L)
                .photoCount(5)
                .build();

        var photoDto = com.sunflower.pinpic.sync.dto.PhotoSyncDto.builder()
                .globalPhotoId(20L)
                .globalClusterId(10L)
                .name("my-photo.jpg")
                .build();

        var request = com.sunflower.pinpic.sync.dto.SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(clusterDto))
                .photos(List.of(photoDto))
                .build();

        when(clusterRepository.findById(10L)).thenReturn(Optional.empty());
        when(photoRepository.findById(20L)).thenReturn(Optional.empty());

        var response = syncService.pushMutations(request, "test@example.com");

        assertEquals("SUCCESS", response.getStatus());

        verify(clusterRepository).save(argThat(cluster ->
                cluster.getClusterId() == null &&
                "device-A".equals(cluster.getLastModifiedDeviceId()) &&
                Long.valueOf(123L).equals(cluster.getUserId())
        ));

        verify(photoRepository).save(argThat(photo ->
                photo.getPhotoId() == null &&
                "device-A".equals(photo.getLastModifiedDeviceId()) &&
                Long.valueOf(123L).equals(photo.getUserId())
        ));
    }

    @Test
    void testPushMutations_GeneratesGlobalIdsAndReturnsMappings() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        when(clusterRepository.save(any())).thenAnswer(invocation -> {
            com.sunflower.pinpic.photo.entity.Cluster c = invocation.getArgument(0);
            c.setClusterId(101L);
            return c;
        });

        when(photoRepository.save(any())).thenAnswer(invocation -> {
            Photo p = invocation.getArgument(0);
            p.setPhotoId(202L);
            return p;
        });

        var clusterDto = ClusterSyncDto.builder()
                .localId("7")
                .globalClusterId(null)
                .photoCount(1)
                .build();

        var photoDto = PhotoSyncDto.builder()
                .localId("42")
                .globalPhotoId(null)
                .name("new-photo.jpg")
                .build();

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(clusterDto))
                .photos(List.of(photoDto))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");

        assertEquals("SUCCESS", response.getStatus());
        assertNotNull(response.getClusterIdMappings());
        assertEquals(1, response.getClusterIdMappings().size());
        assertEquals("7", response.getClusterIdMappings().get(0).getLocalId());
        assertEquals("101", response.getClusterIdMappings().get(0).getGlobalId());

        assertNotNull(response.getPhotoIdMappings());
        assertEquals(1, response.getPhotoIdMappings().size());
        assertEquals("42", response.getPhotoIdMappings().get(0).getLocalId());
        assertEquals("202", response.getPhotoIdMappings().get(0).getGlobalId());

        verify(clusterRepository).save(any());
        verify(photoRepository).save(any());
    }
}
