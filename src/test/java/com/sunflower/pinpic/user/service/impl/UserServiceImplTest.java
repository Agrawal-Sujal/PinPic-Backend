package com.sunflower.pinpic.user.service.impl;

import com.sunflower.pinpic.common.dto.PagedResponseDto;
import com.sunflower.pinpic.common.exception.ConflictException;
import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.photo.dto.InitiateUploadResponseDto;
import com.sunflower.pinpic.photo.dto.UserClusterResponseDto;
import com.sunflower.pinpic.photo.dto.UserPhotoResponseDto;
import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Location;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.storage.S3Service;
import com.sunflower.pinpic.user.dto.ProfilePhotoConfirmResponseDto;
import com.sunflower.pinpic.user.dto.UpdateProfileRequestDto;
import com.sunflower.pinpic.user.dto.UserProfileResponseDto;
import com.sunflower.pinpic.user.entity.Follower;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.FollowerRepository;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private FollowerRepository followerRepository;

    @Mock
    private S3Service s3Service;

    @Mock
    private PhotoRepository photoRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @InjectMocks
    private UserServiceImpl userService;

    private final User viewer = User.builder()
            .id(1L)
            .email("viewer@example.com")
            .mobileNumber("1111111111")
            .username("viewer")
            .name("Viewer")
            .build();

    private final User other = User.builder()
            .id(2L)
            .email("other@example.com")
            .mobileNumber("2222222222")
            .username("other")
            .name("Other")
            .build();

    @Test
    void getProfile_includesPrivateFieldsForSelf() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));

        UserProfileResponseDto dto = userService.getProfile("viewer@example.com");

        assertEquals("viewer@example.com", dto.getEmail());
        assertEquals("1111111111", dto.getMobileNumber());
    }

    @Test
    void getUserProfileById_omitsPrivateFieldsForOtherUser() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(followerRepository.existsByFollowerIdAndFollowingId(1L, 2L)).thenReturn(false);

        UserProfileResponseDto dto = userService.getUserProfileById("viewer@example.com", 2L);

        assertNull(dto.getEmail());
        assertNull(dto.getMobileNumber());
        assertEquals("other", dto.getUsername());
    }

    @Test
    void getUserProfileById_includesPrivateFieldsForSelf() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(viewer));
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(followerRepository.existsByFollowerIdAndFollowingId(1L, 1L)).thenReturn(false);

        UserProfileResponseDto dto = userService.getUserProfileById("viewer@example.com", 1L);

        assertEquals("viewer@example.com", dto.getEmail());
        assertEquals("1111111111", dto.getMobileNumber());
    }

    @Test
    void searchUsers_escapesWildcardsAndOmitsPrivateFields() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.searchUsers(eq("100\\%\\_user\\\\"), eq(1L), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of(other));
        when(followerRepository.findAllByFollowerId(1L)).thenReturn(List.of());

        List<UserProfileResponseDto> results = userService.searchUsers("viewer@example.com", "100%_user\\");

        assertEquals(1, results.size());
        assertNull(results.get(0).getEmail());
        assertNull(results.get(0).getMobileNumber());
        assertEquals("other", results.get(0).getUsername());
        assertFalse(results.get(0).getIsFollowing());
        verify(followerRepository, never()).existsByFollowerIdAndFollowingId(anyLong(), anyLong());
    }

    @Test
    void getFollowers_omitsPrivateFieldsForOtherUsersOnly() {
        when(followerRepository.findAllByFollowingId(99L))
                .thenReturn(List.of(
                        Follower.builder().followerId(1L).followingId(99L).build(),
                        Follower.builder().followerId(2L).followingId(99L).build()
                ));
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(followerRepository.findAllByFollowerId(1L)).thenReturn(List.of());
        when(userRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(viewer, other));

        List<UserProfileResponseDto> followers = userService.getFollowers("viewer@example.com", 99L);

        assertEquals(2, followers.size());
        assertEquals("viewer@example.com", followers.get(0).getEmail());
        assertEquals("1111111111", followers.get(0).getMobileNumber());
        assertNull(followers.get(1).getEmail());
        assertNull(followers.get(1).getMobileNumber());
    }

    @Test
    void getUserClusters_filtersCrossTenantPhotosAndPrivateOrForeignThumbnail() {
        Location loc = Location.builder().latitude(12.0).longitude(77.0).build();
        Cluster cluster = Cluster.builder()
                .clusterId(10L)
                .userId(2L)
                .location(loc)
                .visibility(Visibility.PUBLIC)
                .thumbnailPhotoId(999L)
                .build();

        Photo validPublicPhoto = Photo.builder()
                .photoId(101L)
                .userId(2L)
                .clusterId(10L)
                .location(loc)
                .visibility(Visibility.PUBLIC)
                .thumbnailUrl("https://cdn/public-thumb.webp")
                .takenAt(LocalDateTime.of(2026, 1, 1, 12, 0))
                .isLocationEdited(true)
                .isDateEdited(true)
                .originalLatitude(10.5)
                .originalLongitude(76.5)
                .originalLocationName("Old Place")
                .originalTakenAt(LocalDateTime.of(2025, 12, 31, 10, 0))
                .build();

        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(clusterRepository.findVisibleClustersForUser(2L, List.of(Visibility.PUBLIC)))
                .thenReturn(List.of(cluster));
        when(photoRepository.findVisiblePhotosForUser(2L, List.of(Visibility.PUBLIC)))
                .thenReturn(List.of(validPublicPhoto));

        List<UserClusterResponseDto> clusters = userService.getUserClusters("viewer@example.com", 2L);

        assertEquals(1, clusters.size());
        UserClusterResponseDto dto = clusters.get(0);
        assertEquals(1, dto.getPhotos().size());
        var photoDto = dto.getPhotos().get(0);
        assertEquals(101L, photoDto.getPhotoId());
        assertTrue(photoDto.getIsLocationEdited());
        assertTrue(photoDto.getIsDateEdited());
        assertEquals(10.5, photoDto.getOriginalLatitude());
        assertEquals(76.5, photoDto.getOriginalLongitude());
        assertEquals("Old Place", photoDto.getOriginalLocationName());
        assertEquals("2025-12-31T10:00", photoDto.getOriginalTakenAt());
        assertEquals(101L, dto.getThumbnailPhotoId());
        assertEquals("https://cdn/public-thumb.webp", dto.getThumbnailUrl());
        verify(photoRepository, never()).findByClusterId(anyLong());
        verify(photoRepository, never()).findById(anyLong());
    }

    @Test
    void initiateProfilePhotoUpload_acceptsExtensionOrFilenameAndRejectsInvalid() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(s3Service.getProfileUploadPresignedUrl(anyString()))
                .thenAnswer(inv -> "https://upload/" + inv.getArgument(0));

        InitiateUploadResponseDto fromExt = userService.initiateProfilePhotoUpload("viewer@example.com", "PNG");
        assertTrue(fromExt.getS3Key().matches("^profiles/1/[0-9a-fA-F-]+\\.png$"));

        InitiateUploadResponseDto fromFilename = userService.initiateProfilePhotoUpload("viewer@example.com", "avatar.jpeg");
        assertTrue(fromFilename.getS3Key().matches("^profiles/1/[0-9a-fA-F-]+\\.jpeg$"));

        assertThrows(IllegalArgumentException.class,
                () -> userService.initiateProfilePhotoUpload("viewer@example.com", "../etc/passwd"));
        assertThrows(IllegalArgumentException.class,
                () -> userService.initiateProfilePhotoUpload("viewer@example.com", "../etc/avatar.png"));
        assertThrows(IllegalArgumentException.class,
                () -> userService.initiateProfilePhotoUpload("viewer@example.com", "bad.html"));
    }

    @Test
    void confirmProfilePhotoUpload_validatesPrefixTraversalExistenceAndPersistsUrl() {
        String validKey = "profiles/1/123e4567-e89b-12d3-a456-426614174000.png";
        String otherUserKey = "profiles/999/123e4567-e89b-12d3-a456-426614174000.png";
        String traversalKey = "profiles/1/../2/123e4567-e89b-12d3-a456-426614174000.png";
        String badNameKey = "profiles/1/not-a-uuid.png";
        String publicUrl = "https://profiles-cdn/" + validKey;

        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));

        assertThrows(IllegalArgumentException.class,
                () -> userService.confirmProfilePhotoUpload("viewer@example.com", otherUserKey));
        assertThrows(IllegalArgumentException.class,
                () -> userService.confirmProfilePhotoUpload("viewer@example.com", traversalKey));
        assertThrows(IllegalArgumentException.class,
                () -> userService.confirmProfilePhotoUpload("viewer@example.com", badNameKey));

        when(s3Service.doesProfileObjectExist(validKey)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class,
                () -> userService.confirmProfilePhotoUpload("viewer@example.com", validKey));
        verify(userRepository, never()).save(viewer);

        when(s3Service.doesProfileObjectExist(validKey)).thenReturn(true);
        when(s3Service.getPublicUrlForProfile(validKey)).thenReturn(publicUrl);

        ProfilePhotoConfirmResponseDto res = userService.confirmProfilePhotoUpload("viewer@example.com", validKey);

        assertEquals(publicUrl, res.getPhotoUrl());
        assertEquals(publicUrl, viewer.getPictureUrl());
        verify(userRepository).save(viewer);
    }

    @Test
    void follow_usesAtomicCountersAndSkipsDuplicate() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(followerRepository.existsByFollowerIdAndFollowingId(1L, 2L)).thenReturn(false);

        userService.follow("viewer@example.com", 2L);

        verify(followerRepository).saveAndFlush(any(Follower.class));
        verify(userRepository).incrementFollowingCount(1L);
        verify(userRepository).incrementFollowerCount(2L);
    }

    @Test
    void follow_duplicateIsNoOp() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(followerRepository.existsByFollowerIdAndFollowingId(1L, 2L)).thenReturn(true);

        userService.follow("viewer@example.com", 2L);

        verify(followerRepository, never()).saveAndFlush(any());
        verify(userRepository, never()).incrementFollowingCount(any());
        verify(userRepository, never()).incrementFollowerCount(any());
    }

    @Test
    void unfollow_onlyDecrementsWhenRowDeleted() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));

        when(followerRepository.deleteByFollowerIdAndFollowingId(1L, 2L)).thenReturn(0);
        userService.unfollow("viewer@example.com", 2L);
        verify(userRepository, never()).decrementFollowingCount(any());
        verify(userRepository, never()).decrementFollowerCount(any());

        when(followerRepository.deleteByFollowerIdAndFollowingId(1L, 2L)).thenReturn(1);
        userService.unfollow("viewer@example.com", 2L);
        verify(userRepository).decrementFollowingCount(1L);
        verify(userRepository).decrementFollowerCount(2L);
    }

    @Test
    void updateProfile_nullKeepsExistingAndBlankClears() {
        User editable = User.builder()
                .id(1L)
                .email("viewer@example.com")
                .name("Viewer")
                .mobileNumber("1111111111")
                .locale("en_US")
                .pictureUrl("https://example.com/pic.png")
                .build();
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(editable));

        UpdateProfileRequestDto request = UpdateProfileRequestDto.builder()
                .name("  Viewer Updated  ")
                .mobileNumber("")
                .locale(null)
                .pictureUrl("   ")
                .build();

        userService.updateProfile("viewer@example.com", request);

        assertEquals("Viewer Updated", editable.getName());
        assertNull(editable.getMobileNumber());
        assertEquals("en_US", editable.getLocale());
        assertNull(editable.getPictureUrl());
        verify(userRepository).save(editable);
    }

    @Test
    void getUserPhotos_returnsPagedMetadataAndClampsBounds() {
        Photo p1 = Photo.builder()
                .photoId(201L)
                .userId(2L)
                .visibility(Visibility.PUBLIC)
                .photoUrl("https://cdn/201.jpg")
                .takenAt(LocalDateTime.of(2026, 2, 1, 12, 0))
                .build();

        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));

        Page<Photo> pageResult = new PageImpl<>(List.of(p1), PageRequest.of(0, 100), 150);
        when(photoRepository.findVisiblePhotosForUserPaged(
                eq(2L),
                eq(List.of(Visibility.PUBLIC)),
                eq(PageRequest.of(0, 100))
        )).thenReturn(pageResult);

        PagedResponseDto<UserPhotoResponseDto> res = userService.getUserPhotos("viewer@example.com", 2L, -3, 500);

        assertEquals(1, res.getContent().size());
        assertEquals(201L, res.getContent().get(0).getPhotoId());
        assertEquals(0, res.getPage());
        assertEquals(100, res.getSize());
        assertEquals(150L, res.getTotalElements());
        assertEquals(2, res.getTotalPages());
        assertTrue(res.isHasNext());
    }

    @Test
    void getUserPhotos_includesPrivateForSelfAndClampsMinSize() {
        when(userRepository.findByEmail("viewer@example.com")).thenReturn(Optional.of(viewer));
        when(userRepository.findById(1L)).thenReturn(Optional.of(viewer));

        Page<Photo> emptyPage = new PageImpl<>(List.of(), PageRequest.of(1, 1), 1);
        when(photoRepository.findVisiblePhotosForUserPaged(
                eq(1L),
                eq(List.of(Visibility.PUBLIC, Visibility.PRIVATE)),
                eq(PageRequest.of(1, 1))
        )).thenReturn(emptyPage);

        PagedResponseDto<UserPhotoResponseDto> res = userService.getUserPhotos("viewer@example.com", 1L, 1, 0);

        assertTrue(res.getContent().isEmpty());
        assertEquals(1, res.getPage());
        assertEquals(1, res.getSize());
        assertFalse(res.isHasNext());
    }

    @Test
    void setUsername_trimsAndThrowsConflictOnDuplicate() {
        when(userRepository.existsByUsername("viewer_1")).thenReturn(true);

        assertThrows(ConflictException.class, () -> userService.setUsername("viewer@example.com", "  viewer_1  "));
        verify(userRepository, never()).save(any());
    }
}
