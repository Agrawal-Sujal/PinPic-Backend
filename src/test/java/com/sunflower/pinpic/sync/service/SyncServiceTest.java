package com.sunflower.pinpic.sync.service;

import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.sync.dto.*;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository.SyncDeltaEntry;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.access.AccessDeniedException;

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
    private SyncDeltaRepository syncDeltaRepository;

    @Mock
    private jakarta.persistence.EntityManager entityManager;

    @Mock
    private jakarta.persistence.Query lockQuery;

    @Mock
    private com.sunflower.pinpic.device.repository.DeviceRepository deviceRepository;

    @Mock
    private com.sunflower.pinpic.photo.service.ClusterIntegrityHelper clusterIntegrityHelper;

    @InjectMocks
    private SyncService syncService;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(123L)
                .email("test@example.com")
                .build();
        lenient().when(entityManager.createNativeQuery(anyString())).thenReturn(lockQuery);
        lenient().when(lockQuery.setParameter(anyString(), any())).thenReturn(lockQuery);
        lenient().when(lockQuery.getSingleResult()).thenReturn(null);
    }

    @Test
    void testPullDeltas_UserNotFoundThrowsException() {
        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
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
                .photoUrl("https://bucket.s3.region.amazonaws.com/123/cloud.jpg")
                .revision(102L)
                .lastModifiedDeviceId("device-B")
                .build();

        when(syncDeltaRepository.findDeltasAfterRevision(123L, 100L, 51))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 1L, 101L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 2L, 102L)
                ));
        when(photoRepository.findAllById(List.of(1L, 2L)))
                .thenReturn(List.of(photo2, photo1));

        var response = syncService.pullDeltas("test@example.com", "device-A", 100L, 50);

        assertNotNull(response);
        assertEquals(102L, response.getNextCursor());
        assertFalse(response.getHasMore());
        assertTrue(response.getClusters().isEmpty());
        assertEquals(2, response.getPhotos().size());
        verify(clusterRepository, never()).findAllById(any());

        // First item is an ECHO from device-A (order preserved despite findAllById returning out of order)
        var p1 = response.getPhotos().get(0);
        assertEquals(1L, p1.getPhotoId());
        assertTrue(p1.getIsEcho());
        assertNull(p1.getPhotoUrl(), "Echoes must not include photo URLs");

        // Second item is an EXTERNAL change from device-B
        var p2 = response.getPhotos().get(1);
        assertEquals(2L, p2.getPhotoId());
        assertFalse(p2.getIsEcho());
        assertEquals("https://bucket.s3.region.amazonaws.com/123/cloud.jpg", p2.getPhotoUrl());
        assertEquals("cloud.jpg", p2.getName());
    }

    @Test
    void testPullDeltas_PaginatesAcrossClustersAndPhotosWithoutSkipping() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        Cluster c1 = Cluster.builder().clusterId(10L).userId(123L).revision(1L).lastModifiedDeviceId("device-B").build();
        Cluster c2 = Cluster.builder().clusterId(11L).userId(123L).revision(2L).lastModifiedDeviceId("device-B").build();
        Cluster c3 = Cluster.builder().clusterId(12L).userId(123L).revision(3L).lastModifiedDeviceId("device-B").build();
        Cluster c4 = Cluster.builder().clusterId(13L).userId(123L).revision(4L).lastModifiedDeviceId("device-B").build();
        Photo p1 = Photo.builder().photoId(20L).userId(123L).revision(5L).lastModifiedDeviceId("device-B").build();
        Photo p2 = Photo.builder().photoId(21L).userId(123L).revision(100L).lastModifiedDeviceId("device-B").build();

        // Page 1 (limit=2 -> fetch 3): clusters rev 1, 2 + lookahead cluster rev 3
        when(syncDeltaRepository.findDeltasAfterRevision(123L, 0L, 3))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 10L, 1L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 11L, 2L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 12L, 3L)
                ));
        when(clusterRepository.findAllById(List.of(10L, 11L))).thenReturn(List.of(c2, c1));

        var page1 = syncService.pullDeltas("test@example.com", "device-A", 0L, 2);
        assertEquals(2L, page1.getNextCursor());
        assertTrue(page1.getHasMore());
        assertEquals(List.of(10L, 11L), page1.getClusters().stream().map(ClusterDeltaDto::getClusterId).toList());
        assertTrue(page1.getPhotos().isEmpty());

        // Page 2 (cursor=2, limit=2 -> fetch 3): clusters rev 3, 4 + lookahead photo rev 5
        when(syncDeltaRepository.findDeltasAfterRevision(123L, 2L, 3))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 12L, 3L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 13L, 4L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 20L, 5L)
                ));
        when(clusterRepository.findAllById(List.of(12L, 13L))).thenReturn(List.of(c4, c3));

        var page2 = syncService.pullDeltas("test@example.com", "device-A", page1.getNextCursor(), 2);
        assertEquals(4L, page2.getNextCursor());
        assertTrue(page2.getHasMore());
        assertEquals(List.of(12L, 13L), page2.getClusters().stream().map(ClusterDeltaDto::getClusterId).toList());
        assertTrue(page2.getPhotos().isEmpty());

        // Page 3 (cursor=4, limit=2 -> fetch 3): exact final 2 photos rev 5, 100 -> hasMore=false
        when(syncDeltaRepository.findDeltasAfterRevision(123L, 4L, 3))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 20L, 5L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 21L, 100L)
                ));
        when(photoRepository.findAllById(List.of(20L, 21L))).thenReturn(List.of(p2, p1));

        var page3 = syncService.pullDeltas("test@example.com", "device-A", page2.getNextCursor(), 2);
        assertEquals(100L, page3.getNextCursor());
        assertFalse(page3.getHasMore());
        assertTrue(page3.getClusters().isEmpty());
        assertEquals(List.of(20L, 21L), page3.getPhotos().stream().map(PhotoDeltaDto::getPhotoId).toList());
    }

    @Test
    void testPullDeltas_MixedPagePreservesRevisionOrder() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        Cluster c1 = Cluster.builder().clusterId(10L).userId(123L).revision(1L).lastModifiedDeviceId("device-B").build();
        Cluster c2 = Cluster.builder().clusterId(11L).userId(123L).revision(4L).lastModifiedDeviceId("device-B").build();
        Photo p1 = Photo.builder().photoId(20L).userId(123L).revision(2L).lastModifiedDeviceId("device-B").build();
        Photo p2 = Photo.builder().photoId(21L).userId(123L).revision(3L).lastModifiedDeviceId("device-B").build();

        when(syncDeltaRepository.findDeltasAfterRevision(123L, 0L, 5))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 10L, 1L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 20L, 2L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 21L, 3L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 11L, 4L)
                ));
        when(clusterRepository.findAllById(List.of(10L, 11L))).thenReturn(List.of(c2, c1));
        when(photoRepository.findAllById(List.of(20L, 21L))).thenReturn(List.of(p2, p1));

        var response = syncService.pullDeltas("test@example.com", "device-A", 0L, 4);

        assertEquals(4L, response.getNextCursor());
        assertFalse(response.getHasMore());
        assertEquals(List.of(10L, 11L), response.getClusters().stream().map(ClusterDeltaDto::getClusterId).toList());
        assertEquals(List.of(20L, 21L), response.getPhotos().stream().map(PhotoDeltaDto::getPhotoId).toList());
    }

    @Test
    void testPullDeltas_EmptyAndClampedLimits() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        when(syncDeltaRepository.findDeltasAfterRevision(eq(123L), anyLong(), anyInt()))
                .thenReturn(List.of());

        var negativeCursor = syncService.pullDeltas("test@example.com", "device-A", -5L, 0);
        assertEquals(0L, negativeCursor.getNextCursor());
        assertFalse(negativeCursor.getHasMore());
        verify(syncDeltaRepository).findDeltasAfterRevision(123L, 0L, SyncService.DEFAULT_PULL_LIMIT + 1);

        var oversizedLimit = syncService.pullDeltas("test@example.com", "device-A", 42L, 10_000);
        assertEquals(42L, oversizedLimit.getNextCursor());
        assertFalse(oversizedLimit.getHasMore());
        verify(syncDeltaRepository).findDeltasAfterRevision(123L, 42L, SyncService.MAX_PULL_LIMIT + 1);

        verify(clusterRepository, never()).findAllById(any());
        verify(photoRepository, never()).findAllById(any());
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

        Cluster existingCluster = Cluster.builder()
                .clusterId(10L)
                .userId(123L)
                .build();
        when(clusterRepository.findById(10L)).thenReturn(Optional.of(existingCluster));
        when(photoRepository.findById(20L)).thenReturn(Optional.empty());

        var response = syncService.pushMutations(request, "test@example.com");

        assertEquals("SUCCESS", response.getStatus());

        verify(clusterRepository).save(argThat(cluster ->
                Long.valueOf(10L).equals(cluster.getClusterId()) &&
                "device-A".equals(cluster.getLastModifiedDeviceId()) &&
                Long.valueOf(123L).equals(cluster.getUserId())
        ));

        // Unknown non-null globalPhotoId (20L) must be rejected, never inserted
        verify(photoRepository, never()).save(any());
        assertNotNull(response.getRejectedPhotos());
        assertEquals(1, response.getRejectedPhotos().size());
        assertEquals("PHOTO_NOT_FOUND", response.getRejectedPhotos().get(0).getReason());
        assertEquals(20L, response.getRejectedPhotos().get(0).getGlobalId());
    }

    @Test
    void testPushMutations_RejectsOtherUsersDeviceId() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        com.sunflower.pinpic.device.entity.Device otherDevice = com.sunflower.pinpic.device.entity.Device.builder()
                .deviceId(77L)
                .userId(999L)
                .lastSeenAt("old")
                .build();
        when(deviceRepository.findById(77L)).thenReturn(Optional.of(otherDevice));

        var request = SyncPushRequestDto.builder()
                .deviceId("77")
                .build();

        assertThrows(AccessDeniedException.class,
                () -> syncService.pushMutations(request, "test@example.com"));
        assertEquals("old", otherDevice.getLastSeenAt());
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void testPushMutations_RejectsOtherUsersThumbnailPhoto() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        Photo otherPhoto = Photo.builder().photoId(55L).userId(999L).build();
        when(photoRepository.findById(55L)).thenReturn(Optional.of(otherPhoto));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(ClusterSyncDto.builder()
                        .localId("1")
                        .thumbnailPhotoGlobalId(55L)
                        .build()))
                .build();

        assertThrows(AccessDeniedException.class,
                () -> syncService.pushMutations(request, "test@example.com"));
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void testPushMutations_RejectsOtherUsersClusterOnPhoto() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        Cluster otherCluster = Cluster.builder().clusterId(66L).userId(999L).build();
        when(clusterRepository.findById(66L)).thenReturn(Optional.of(otherCluster));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .photos(List.of(PhotoSyncDto.builder()
                        .localId("1")
                        .globalClusterId(66L)
                        .build()))
                .build();

        assertThrows(AccessDeniedException.class,
                () -> syncService.pushMutations(request, "test@example.com"));
        verify(photoRepository, never()).save(any());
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
        assertEquals(101L, response.getClusterIdMappings().get(0).getGlobalId());

        assertNotNull(response.getPhotoIdMappings());
        assertEquals(1, response.getPhotoIdMappings().size());
        assertEquals("42", response.getPhotoIdMappings().get(0).getLocalId());
        assertEquals(202L, response.getPhotoIdMappings().get(0).getGlobalId());

        verify(clusterRepository).save(any());
        verify(photoRepository).save(any());
    }

    @Test
    void testParseDateTime_PreservesUtcAndRejectsInvalid() {
        assertNull(syncService.parseDateTime(null));
        assertNull(syncService.parseDateTime("   "));

        assertEquals(
                LocalDateTime.of(2026, 12, 31, 10, 30, 0),
                syncService.parseDateTime("2026-12-31T10:30:00Z")
        );
        assertEquals(
                LocalDateTime.of(2026, 12, 31, 5, 0, 0),
                syncService.parseDateTime("2026-12-31T10:30:00+05:30")
        );
        assertEquals(
                LocalDateTime.of(2026, 12, 31, 10, 30, 0),
                syncService.parseDateTime("2026-12-31T10:30:00")
        );
        assertEquals(
                LocalDateTime.of(2026, 12, 31, 10, 30, 15),
                syncService.parseDateTime("2026-12-31 10:30:15")
        );
        assertEquals(
                LocalDateTime.of(2026, 12, 31, 0, 0, 0),
                syncService.parseDateTime("2026-12-31")
        );

        assertThrows(IllegalArgumentException.class, () -> syncService.parseDateTime("not-a-date"));
    }

    @Test
    void testPushMutations_SkipsStaleRevisions() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        Cluster existingCluster = Cluster.builder()
                .clusterId(10L)
                .userId(123L)
                .revision(50L)
                .photoCount(5)
                .build();
        Photo existingPhoto = Photo.builder()
                .photoId(20L)
                .userId(123L)
                .revision(50L)
                .name("Sunset")
                .build();

        when(clusterRepository.findById(10L)).thenReturn(Optional.of(existingCluster));
        when(photoRepository.findById(20L)).thenReturn(Optional.of(existingPhoto));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-B")
                .clusters(List.of(ClusterSyncDto.builder()
                        .globalClusterId(10L)
                        .revision(40L)
                        .photoCount(1)
                        .build()))
                .photos(List.of(PhotoSyncDto.builder()
                        .globalPhotoId(20L)
                        .revision(40L)
                        .name("Beach")
                        .build()))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");
        assertEquals("SUCCESS", response.getStatus());
        assertEquals(5, existingCluster.getPhotoCount());
        assertEquals("Sunset", existingPhoto.getName());
        verify(clusterRepository, never()).save(any());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void testPushMutations_DoesNotResurrectDeletedItems() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        LocalDateTime deletedTime = LocalDateTime.of(2026, 12, 1, 12, 0, 0);

        Cluster deletedCluster = Cluster.builder()
                .clusterId(10L)
                .userId(123L)
                .deletedAt(deletedTime)
                .revision(10L)
                .build();
        Photo deletedPhoto = Photo.builder()
                .photoId(20L)
                .userId(123L)
                .deletedAt(deletedTime)
                .name("Old")
                .revision(10L)
                .build();

        when(clusterRepository.findById(10L)).thenReturn(Optional.of(deletedCluster));
        when(photoRepository.findById(20L)).thenReturn(Optional.of(deletedPhoto));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-B")
                .clusters(List.of(ClusterSyncDto.builder()
                        .globalClusterId(10L)
                        .isDeleted(false)
                        .revision(12L)
                        .photoCount(3)
                        .build()))
                .photos(List.of(PhotoSyncDto.builder()
                        .globalPhotoId(20L)
                        .isDeleted(false)
                        .revision(12L)
                        .name("Edited")
                        .build()))
                .build();

        syncService.pushMutations(request, "test@example.com");

        assertEquals(deletedTime, deletedCluster.getDeletedAt());
        assertEquals(deletedTime, deletedPhoto.getDeletedAt());
        assertEquals("Old", deletedPhoto.getName());
        verify(clusterRepository, never()).save(any());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void testPushMutations_SkipsTombstoneForMissingOrUnsyncedItems() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        when(clusterRepository.findById(999L)).thenReturn(Optional.empty());
        when(photoRepository.findById(888L)).thenReturn(Optional.empty());

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(
                        ClusterSyncDto.builder().globalClusterId(null).isDeleted(true).build(),
                        ClusterSyncDto.builder().globalClusterId(999L).isDeleted(true).build()
                ))
                .photos(List.of(
                        PhotoSyncDto.builder().globalPhotoId(null).isDeleted(true).build(),
                        PhotoSyncDto.builder().globalPhotoId(888L).isDeleted(true).build()
                ))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");
        assertEquals("SUCCESS", response.getStatus());
        verify(clusterRepository, never()).save(any());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void testPushMutations_RejectsUnknownGlobalId() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        when(clusterRepository.findById(999L)).thenReturn(Optional.empty());
        when(photoRepository.findById(888L)).thenReturn(Optional.empty());

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(ClusterSyncDto.builder()
                        .localId("c-local")
                        .globalClusterId(999L)
                        .build()))
                .photos(List.of(PhotoSyncDto.builder()
                        .localId("p-local")
                        .globalPhotoId(888L)
                        .name("recreate.jpg")
                        .build()))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");

        assertTrue(response.getClusterIdMappings().isEmpty());
        assertTrue(response.getPhotoIdMappings().isEmpty());
        assertEquals(1, response.getRejectedClusters().size());
        assertEquals("CLUSTER_NOT_FOUND", response.getRejectedClusters().get(0).getReason());
        assertEquals(1, response.getRejectedPhotos().size());
        assertEquals("PHOTO_NOT_FOUND", response.getRejectedPhotos().get(0).getReason());
        verify(clusterRepository, never()).save(any());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void testPushMutations_PhotoDeleteRecalculatesClusterCountsAndThumbnail() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        Photo deletedPhoto = Photo.builder()
                .photoId(20L)
                .userId(123L)
                .clusterId(10L)
                .visibility(com.sunflower.pinpic.photo.entity.Visibility.PUBLIC)
                .build();

        when(photoRepository.findById(20L)).thenReturn(Optional.of(deletedPhoto));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .photos(List.of(PhotoSyncDto.builder()
                        .globalPhotoId(20L)
                        .isDeleted(true)
                        .build()))
                .build();

        syncService.pushMutations(request, "test@example.com");

        assertNotNull(deletedPhoto.getDeletedAt());
        verify(clusterIntegrityHelper).recalculateClusters(eq(java.util.Set.of(10L)), eq(123L), any());
    }

    @Test
    void testPushMutations_RejectsDeletingNonEmptyCluster() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        Cluster nonEmpty = Cluster.builder().clusterId(10L).userId(123L).photoCount(2).build();
        when(clusterRepository.findById(10L)).thenReturn(Optional.of(nonEmpty));
        when(clusterIntegrityHelper.hasActivePhotos(10L, 123L)).thenReturn(true);

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(ClusterSyncDto.builder()
                        .globalClusterId(10L)
                        .isDeleted(true)
                        .build()))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");
        assertNull(nonEmpty.getDeletedAt());
        assertEquals(1, response.getRejectedClusters().size());
        assertEquals("CLUSTER_NOT_EMPTY", response.getRejectedClusters().get(0).getReason());
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void testPullDeltas_EmitsUtcZTimestampsAndClearFlags() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        Photo photo = Photo.builder()
                .photoId(2L)
                .userId(123L)
                .name("cleared.jpg")
                .clusterId(null)
                .location(null)
                .takenAt(LocalDateTime.of(2026, 4, 12, 10, 30, 0))
                .revision(5L)
                .lastModifiedDeviceId("device-B")
                .build();
        Cluster cluster = Cluster.builder()
                .clusterId(10L)
                .userId(123L)
                .thumbnailPhotoId(null)
                .revision(6L)
                .lastModifiedDeviceId("device-B")
                .build();

        when(syncDeltaRepository.findDeltasAfterRevision(123L, 0L, 51))
                .thenReturn(List.of(
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_PHOTO, 2L, 5L),
                        new SyncDeltaEntry(SyncDeltaRepository.ENTITY_CLUSTER, 10L, 6L)
                ));
        when(photoRepository.findAllById(List.of(2L))).thenReturn(List.of(photo));
        when(clusterRepository.findAllById(List.of(10L))).thenReturn(List.of(cluster));

        var response = syncService.pullDeltas("test@example.com", "device-A", 0L, 50);

        PhotoDeltaDto p = response.getPhotos().get(0);
        assertEquals("2026-04-12T10:30:00.000Z", p.getTakenAt());
        assertTrue(Boolean.TRUE.equals(p.getClusterCleared()));
        assertTrue(Boolean.TRUE.equals(p.getLocationCleared()));

        ClusterDeltaDto c = response.getClusters().get(0);
        assertTrue(Boolean.TRUE.equals(c.getThumbnailCleared()));
    }

    @Test
    void testPushMutations_AdvisoryLockFailurePropagates() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));
        when(lockQuery.getSingleResult()).thenThrow(new RuntimeException("lock failed"));

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .build();

        assertThrows(RuntimeException.class,
                () -> syncService.pushMutations(request, "test@example.com"));
        verify(clusterRepository, never()).save(any());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void testPushMutations_LinksPhotoToOfflineCreatedClusterViaLocalClusterId() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(testUser));

        when(clusterRepository.save(any())).thenAnswer(invocation -> {
            Cluster c = invocation.getArgument(0);
            c.setClusterId(101L);
            return c;
        });
        when(photoRepository.save(any())).thenAnswer(invocation -> {
            Photo p = invocation.getArgument(0);
            p.setPhotoId(202L);
            return p;
        });

        var request = SyncPushRequestDto.builder()
                .deviceId("device-A")
                .clusters(List.of(ClusterSyncDto.builder()
                        .localId("local-cluster-1")
                        .globalClusterId(null)
                        .build()))
                .photos(List.of(PhotoSyncDto.builder()
                        .localId("local-photo-1")
                        .localClusterId("local-cluster-1")
                        .globalClusterId(null)
                        .name("linked.jpg")
                        .build()))
                .build();

        var response = syncService.pushMutations(request, "test@example.com");

        assertEquals("SUCCESS", response.getStatus());
        assertEquals(101L, response.getClusterIdMappings().get(0).getGlobalId());
        assertEquals(202L, response.getPhotoIdMappings().get(0).getGlobalId());
        verify(photoRepository).save(argThat(photo ->
                Long.valueOf(101L).equals(photo.getClusterId()) &&
                "linked.jpg".equals(photo.getName())
        ));
    }
}
