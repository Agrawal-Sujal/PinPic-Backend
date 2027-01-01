package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.photo.dto.InitiateUploadRequestDto;
import com.sunflower.pinpic.photo.dto.PhotoInitiateUploadResponseDto;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.storage.S3Service;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PhotoServiceTest {

    @Mock
    private PhotoRepository photoRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private S3Service s3Service;

    @Mock
    private ClusterIntegrityHelper clusterIntegrityHelper;

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query lockQuery;

    @InjectMocks
    private PhotoService photoService;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = User.builder()
                .id(42L)
                .email("owner@example.com")
                .build();
    }

    @Test
    void deletePhoto_acquiresAdvisoryLockBeforeSave() {
        Photo photo = Photo.builder()
                .photoId(1L)
                .userId(owner.getId())
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findById(1L)).thenReturn(Optional.of(photo));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        photoService.deletePhoto(1L, owner.getEmail());

        InOrder inOrder = inOrder(lockQuery, photoRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(photoRepository).findById(1L);
        inOrder.verify(photoRepository).save(photo);
        assertNotNull(photo.getDeletedAt());
        assertNotNull(photo.getEditedAt());
        assertNull(photo.getLastModifiedDeviceId());
    }

    @Test
    void deletePhoto_unauthorizedUser_throws() {
        Photo other = Photo.builder()
                .photoId(2L)
                .userId(99L)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findById(2L)).thenReturn(Optional.of(other));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        assertThrows(AccessDeniedException.class,
                () -> photoService.deletePhoto(2L, owner.getEmail()));

        assertNull(other.getDeletedAt());
        verify(photoRepository, never()).save(any());
    }

    @Test
    void deletePhotos_acquiresAdvisoryLockBeforeSaveAll_onlySavesOwnedPhotos() {
        Photo owned = Photo.builder().photoId(10L).userId(owner.getId()).build();
        Photo other = Photo.builder().photoId(11L).userId(99L).build();
        List<Photo> photos = List.of(owned, other);

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findAllById(List.of(10L, 11L))).thenReturn(photos);
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        photoService.deletePhotos(List.of(10L, 11L), owner.getEmail());

        InOrder inOrder = inOrder(lockQuery, photoRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(photoRepository).saveAll(List.of(owned));
        assertNotNull(owned.getDeletedAt());
        assertNotNull(owned.getEditedAt());
        assertNull(other.getDeletedAt());
    }

    @Test
    void deletePhotos_skipsAlreadyDeletedPhotosAndPreservesTimestamp() {
        LocalDateTime originalDeletedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        Photo alreadyDeleted = Photo.builder()
                .photoId(12L)
                .userId(owner.getId())
                .deletedAt(originalDeletedAt)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findAllById(List.of(12L))).thenReturn(List.of(alreadyDeleted));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        photoService.deletePhotos(List.of(12L), owner.getEmail());

        assertEquals(originalDeletedAt, alreadyDeleted.getDeletedAt());
        verify(photoRepository, never()).saveAll(any());
    }

    @Test
    void deletePhotos_filtersNullAndDuplicateIds() {
        Photo owned = Photo.builder().photoId(10L).userId(owner.getId()).build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findAllById(List.of(10L))).thenReturn(List.of(owned));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        photoService.deletePhotos(Arrays.asList(10L, null, 10L), owner.getEmail());

        verify(photoRepository).findAllById(List.of(10L));
        verify(photoRepository).saveAll(List.of(owned));
        assertNotNull(owned.getDeletedAt());
    }

    @Test
    void deletePhotos_allNullIds_isNoOp() {
        photoService.deletePhotos(Arrays.asList(null, null), owner.getEmail());

        verifyNoInteractions(userRepository, photoRepository, entityManager);
    }

    @Test
    void deletePhotos_emptyList_isNoOp() {
        photoService.deletePhotos(List.of(), owner.getEmail());

        verifyNoInteractions(userRepository, photoRepository, entityManager);
    }

    @Test
    void initiateUpload_sanitizesPathTraversalAndGeneratesSafeKeys() {
        InitiateUploadRequestDto request = new InitiateUploadRequestDto();
        request.setName("../../evil/my photo (1).JPG");
        when(s3Service.getUploadPresignedUrl(anyString())).thenAnswer(inv -> "https://upload/" + inv.getArgument(0));
        when(s3Service.getPublicUrlForPhoto(anyString())).thenAnswer(inv -> "https://cdn/" + inv.getArgument(0));

        PhotoInitiateUploadResponseDto response = photoService.initiateUpload(request, 42L);

        assertTrue(response.getPhotoUrl().matches("^https://cdn/42/original/[0-9a-fA-F-]+_my_photo_1\\.jpg$"));
        assertTrue(response.getPreviewUrl().matches("^https://cdn/42/preview/[0-9a-fA-F-]+_my_photo_1\\.webp$"));
        assertTrue(response.getThumbnailUrl().matches("^https://cdn/42/thumbnail/[0-9a-fA-F-]+_my_photo_1\\.webp$"));
    }

    @Test
    void initiateUpload_rejectsUnsupportedExtensions() {
        for (String name : List.of("shell.sh", "evil.svg", "photo.exe", "noext")) {
            InitiateUploadRequestDto req = new InitiateUploadRequestDto();
            req.setName(name);
            assertThrows(IllegalArgumentException.class,
                    () -> photoService.initiateUpload(req, 42L));
        }
        verifyNoInteractions(s3Service);
    }
}
