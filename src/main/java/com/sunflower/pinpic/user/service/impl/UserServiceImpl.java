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
import com.sunflower.pinpic.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final FollowerRepository followerRepository;
    private final S3Service s3Service;
    private final PhotoRepository photoRepository;
    private final ClusterRepository clusterRepository;

    @Override
    @Transactional
    public void setUsername(String email, String username) {
        String normalizedUsername = username != null ? username.trim() : null;
        if (normalizedUsername == null || normalizedUsername.isEmpty()) {
            throw new IllegalArgumentException("Username cannot be blank");
        }
        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new ConflictException("Username is already taken");
        }
        
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        
        user.setUsername(normalizedUsername);
        userRepository.save(user);
    }

    @Override
    public UserProfileResponseDto getProfile(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return mapToDto(user, true);
    }

    @Override
    @Transactional
    public void updateProfile(String email, UpdateProfileRequestDto requestDto) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        
        if (requestDto.getName() != null) {
            user.setName(blankToNull(requestDto.getName()));
        }
        if (requestDto.getMobileNumber() != null) {
            user.setMobileNumber(blankToNull(requestDto.getMobileNumber()));
        }
        if (requestDto.getLocale() != null) {
            user.setLocale(blankToNull(requestDto.getLocale()));
        }
        if (requestDto.getPictureUrl() != null) {
            user.setPictureUrl(blankToNull(requestDto.getPictureUrl()));
        }
        
        userRepository.save(user);
    }

    @Override
    @Transactional
    public void follow(String email, Long followingId) {
        User followerUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        
        if (followerUser.getId().equals(followingId)) {
            throw new IllegalArgumentException("Cannot follow yourself");
        }
        
        User followingUser = userRepository.findById(followingId)
                .orElseThrow(() -> new ResourceNotFoundException("Following user not found"));
                
        if (followerRepository.existsByFollowerIdAndFollowingId(followerUser.getId(), followingId)) {
            return;
        }
        
        Follower follow = Follower.builder()
                .followerId(followerUser.getId())
                .followingId(followingId)
                .build();
        try {
            followerRepository.saveAndFlush(follow);
        } catch (DataIntegrityViolationException ignored) {
            return;
        }
        
        userRepository.incrementFollowingCount(followerUser.getId());
        userRepository.incrementFollowerCount(followingUser.getId());
    }

    @Override
    @Transactional
    public void unfollow(String email, Long followingId) {
        User followerUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
                
        int deleted = followerRepository.deleteByFollowerIdAndFollowingId(followerUser.getId(), followingId);
        if (deleted == 0) {
            return;
        }
        
        userRepository.decrementFollowingCount(followerUser.getId());
        userRepository.decrementFollowerCount(followingId);
    }

    @Override
    public List<UserProfileResponseDto> getFollowers(String email, Long userId) {
        List<Follower> followers = followerRepository.findAllByFollowingId(userId);
        List<Long> followerIds = followers.stream()
                .map(Follower::getFollowerId)
                .collect(Collectors.toList());

        return mapUsersWithFollowingStatus(email, followerIds);
    }

    @Override
    public List<UserProfileResponseDto> getFollowings(String email, Long userId) {
        List<Follower> followings = followerRepository.findAllByFollowerId(userId);
        List<Long> followingIds = followings.stream()
                .map(Follower::getFollowingId)
                .collect(Collectors.toList());

        return mapUsersWithFollowingStatus(email, followingIds);
    }

    private List<UserProfileResponseDto> mapUsersWithFollowingStatus(String email, List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyList();
        }

        Long currentUserId = null;
        Set<Long> currentUserFollowingIds = Collections.emptySet();
        if (email != null) {
            User currentUser = userRepository.findByEmail(email).orElse(null);
            if (currentUser != null) {
                currentUserId = currentUser.getId();
                currentUserFollowingIds = followerRepository.findAllByFollowerId(currentUser.getId()).stream()
                        .map(Follower::getFollowingId)
                        .collect(Collectors.toSet());
            }
        }

        final Long viewerId = currentUserId;
        final Set<Long> followingSet = currentUserFollowingIds;
        return userRepository.findByIdIn(userIds).stream()
                .map(user -> {
                    boolean isSelf = viewerId != null && viewerId.equals(user.getId());
                    UserProfileResponseDto dto = mapToDto(user, isSelf);
                    dto.setIsFollowing(followingSet.contains(user.getId()));
                    return dto;
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<UserProfileResponseDto> searchUsers(String email, String query) {
        if (query == null || query.trim().isEmpty()) {
            return java.util.Collections.emptyList();
        }
        User currentUser = (email != null) ? userRepository.findByEmail(email).orElse(null) : null;
        Long currentUserId = (currentUser != null) ? currentUser.getId() : null;

        String escapedQuery = escapeLikePattern(query.trim());
        List<User> users = userRepository.searchUsers(escapedQuery, currentUserId, PageRequest.of(0, 50));

        Set<Long> followingIds = (currentUserId != null)
                ? followerRepository.findAllByFollowerId(currentUserId).stream()
                        .map(Follower::getFollowingId)
                        .collect(Collectors.toSet())
                : Collections.emptySet();

        return users.stream().map(user -> {
            UserProfileResponseDto dto = mapToDto(user, false);
            dto.setIsFollowing(followingIds.contains(user.getId()));
            return dto;
        }).collect(Collectors.toList());
    }

    @Override
    public UserProfileResponseDto getUserProfileById(String email, Long userId) {
        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User currentUser = (email != null) ? userRepository.findByEmail(email).orElse(null) : null;
        boolean isSelf = currentUser != null && currentUser.getId().equals(targetUser.getId());
        UserProfileResponseDto dto = mapToDto(targetUser, isSelf);
        if (currentUser != null) {
            dto.setIsFollowing(followerRepository.existsByFollowerIdAndFollowingId(currentUser.getId(), targetUser.getId()));
        }
        return dto;
    }

    private static final int MAX_USER_PHOTOS_PAGE_SIZE = 100;

    @Override
    @Transactional(readOnly = true)
    public PagedResponseDto<UserPhotoResponseDto> getUserPhotos(String email, Long userId, int page, int size) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Target user not found"));

        List<Visibility> allowedVisibilities = new ArrayList<>();
        allowedVisibilities.add(Visibility.PUBLIC);

        if (currentUser.getId().equals(userId)) {
            allowedVisibilities.add(Visibility.PRIVATE);
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_USER_PHOTOS_PAGE_SIZE);

        Page<Photo> photoPage = photoRepository.findVisiblePhotosForUserPaged(
                userId,
                allowedVisibilities,
                PageRequest.of(safePage, safeSize)
        );

        return PagedResponseDto.from(
                photoPage,
                photo -> toUserPhotoDto(photo, photo.getClusterId(), photo.getLocation())
        );
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<UserClusterResponseDto> getUserClusters(String email, Long userId) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Target user not found"));

        List<Visibility> allowedVisibilities = new ArrayList<>();
        allowedVisibilities.add(Visibility.PUBLIC);

        if (currentUser.getId().equals(userId)) {
            allowedVisibilities.add(Visibility.PRIVATE);
        }

        List<Cluster> clusters = clusterRepository.findVisibleClustersForUser(userId, allowedVisibilities);
        List<Photo> allVisibleUserPhotos = photoRepository.findVisiblePhotosForUser(userId, allowedVisibilities);

        Map<Long, List<Photo>> visiblePhotosByClusterId = new HashMap<>();
        for (Photo p : allVisibleUserPhotos) {
            if (p.getClusterId() != null) {
                visiblePhotosByClusterId.computeIfAbsent(p.getClusterId(), k -> new ArrayList<>()).add(p);
            }
        }

        List<UserClusterResponseDto> result = new ArrayList<>();
        Set<Long> processedClusterIds = new HashSet<>();

        for (Cluster cluster : clusters) {
            processedClusterIds.add(cluster.getClusterId());

            List<Photo> visiblePhotos = new ArrayList<>(
                    visiblePhotosByClusterId.getOrDefault(cluster.getClusterId(), Collections.emptyList())
            );
            visiblePhotos.sort((p1, p2) -> {
                LocalDateTime t1 = p1.getTakenAt() != null ? p1.getTakenAt() : p1.getUploadedAt();
                LocalDateTime t2 = p2.getTakenAt() != null ? p2.getTakenAt() : p2.getUploadedAt();
                if (t1 == null && t2 == null) return 0;
                if (t1 == null) return 1;
                if (t2 == null) return -1;
                return t2.compareTo(t1);
            });

            if (visiblePhotos.isEmpty()) {
                continue;
            }

            List<UserPhotoResponseDto> photoDtos = visiblePhotos.stream()
                    .map(photo -> toUserPhotoDto(
                            photo,
                            photo.getClusterId() != null ? photo.getClusterId() : cluster.getClusterId(),
                            photo.getLocation() != null ? photo.getLocation() : cluster.getLocation()
                    ))
                    .collect(Collectors.toList());

            Long thumbnailPhotoId = null;
            String thumbnailUrl = null;
            if (cluster.getThumbnailPhotoId() != null) {
                Photo thumb = visiblePhotos.stream()
                        .filter(p -> cluster.getThumbnailPhotoId().equals(p.getPhotoId()))
                        .findFirst()
                        .orElse(null);
                if (thumb != null) {
                    thumbnailPhotoId = thumb.getPhotoId();
                    thumbnailUrl = thumb.getThumbnailUrl();
                }
            }
            if (thumbnailUrl == null && !photoDtos.isEmpty()) {
                thumbnailPhotoId = photoDtos.get(0).getPhotoId();
                thumbnailUrl = photoDtos.get(0).getThumbnailUrl();
            }

            Visibility derivedVisibility = visiblePhotos.stream().anyMatch(p -> p.getVisibility() == Visibility.PUBLIC)
                    ? Visibility.PUBLIC
                    : Visibility.PRIVATE;

            result.add(UserClusterResponseDto.builder()
                    .clusterId(String.valueOf(cluster.getClusterId()))
                    .userId(cluster.getUserId())
                    .location(cluster.getLocation())
                    .thumbnailPhotoId(thumbnailPhotoId)
                    .thumbnailUrl(thumbnailUrl)
                    .photoCount(photoDtos.size())
                    .visibility(derivedVisibility)
                    .photos(photoDtos)
                    .build());
        }

        // Include any geo-tagged photos not in a named active cluster
        for (Photo p : allVisibleUserPhotos) {
            if (p.getLocation() != null && p.getLocation().getLatitude() != null && p.getLocation().getLongitude() != null) {
                if (p.getClusterId() == null || !processedClusterIds.contains(p.getClusterId())) {
                    UserPhotoResponseDto photoDto = toUserPhotoDto(p, null, p.getLocation());

                    result.add(UserClusterResponseDto.builder()
                            .clusterId("photo_" + p.getPhotoId())
                            .userId(p.getUserId())
                            .location(p.getLocation())
                            .thumbnailPhotoId(p.getPhotoId())
                            .thumbnailUrl(p.getThumbnailUrl())
                            .photoCount(1)
                            .visibility(p.getVisibility())
                            .photos(java.util.Collections.singletonList(photoDto))
                            .build());
                }
            }
        }

        return result;
    }

    private UserPhotoResponseDto toUserPhotoDto(Photo photo, Long clusterId, Location location) {
        return UserPhotoResponseDto.builder()
                .photoId(photo.getPhotoId())
                .userId(photo.getUserId())
                .clusterId(clusterId)
                .location(location)
                .name(photo.getName())
                .photoUrl(photo.getPhotoUrl())
                .previewUrl(photo.getPreviewUrl())
                .thumbnailUrl(photo.getThumbnailUrl())
                .visibility(photo.getVisibility() != null ? photo.getVisibility().name() : null)
                .takenAt(photo.getTakenAt() != null ? photo.getTakenAt().toString() : null)
                .isLocationEdited(Boolean.TRUE.equals(photo.getIsLocationEdited()))
                .isDateEdited(Boolean.TRUE.equals(photo.getIsDateEdited()))
                .originalLatitude(photo.getOriginalLatitude())
                .originalLongitude(photo.getOriginalLongitude())
                .originalLocationName(photo.getOriginalLocationName())
                .originalTakenAt(photo.getOriginalTakenAt() != null ? photo.getOriginalTakenAt().toString() : null)
                .build();
    }

    @Override
    public InitiateUploadResponseDto initiateProfilePhotoUpload(String email, String extension) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (extension == null || extension.isBlank()
                || extension.contains("..") || extension.contains("/") || extension.contains("\\")) {
            throw new IllegalArgumentException("Invalid image file name or extension");
        }
        String normalizedExt = S3Service.extractAllowedImageExtension(extension);

        String s3Key = "profiles/" + user.getId() + "/" + UUID.randomUUID() + "." + normalizedExt;
        String presignedUrl = s3Service.getProfileUploadPresignedUrl(s3Key);

        return new InitiateUploadResponseDto(s3Key, presignedUrl);
    }

    @Override
    public com.sunflower.pinpic.user.dto.ProfilePhotoConfirmResponseDto confirmProfilePhotoUpload(String email, String s3Key) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!S3Service.isValidProfilePhotoKey(user.getId(), s3Key)) {
            throw new IllegalArgumentException("Invalid profile photo key");
        }
        if (!s3Service.doesProfileObjectExist(s3Key)) {
            throw new ResourceNotFoundException("Profile photo object not found");
        }

        String publicUrl = s3Service.getPublicUrlForProfile(s3Key);
        user.setPictureUrl(publicUrl);
        userRepository.save(user);

        return new ProfilePhotoConfirmResponseDto(publicUrl);
    }

    @Override
    @Transactional
    public void deleteAccount(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Long userId = user.getId();

        // Collect S3 URLs to delete after transaction commits
        String profileUrl = user.getPictureUrl();
        Set<String> photoUrls = new HashSet<>();
        for (Photo photo : photoRepository.findByUserId(userId)) {
            if (photo.getPhotoUrl() != null && !photo.getPhotoUrl().isBlank()) {
                photoUrls.add(photo.getPhotoUrl());
            }
            if (photo.getPreviewUrl() != null && !photo.getPreviewUrl().isBlank()) {
                photoUrls.add(photo.getPreviewUrl());
            }
            if (photo.getThumbnailUrl() != null && !photo.getThumbnailUrl().isBlank()) {
                photoUrls.add(photo.getThumbnailUrl());
            }
        }

        // Update cached follower/following counts on other users before cascade delete removes follower rows
        List<Follower> outgoingFollows = followerRepository.findAllByFollowerId(userId);
        for (Follower follow : outgoingFollows) {
            if (follow.getFollowingId() != null && !follow.getFollowingId().equals(userId)) {
                userRepository.decrementFollowerCount(follow.getFollowingId());
            }
        }

        List<Follower> incomingFollows = followerRepository.findAllByFollowingId(userId);
        for (Follower follow : incomingFollows) {
            if (follow.getFollowerId() != null && !follow.getFollowerId().equals(userId)) {
                userRepository.decrementFollowingCount(follow.getFollowerId());
            }
        }

        // Delete user; DB ON DELETE CASCADE removes followers, devices, clusters, photos, and auth_tokens
        userRepository.delete(user);
        userRepository.flush();

        // Best-effort S3 cleanup after commit so a rollback never deletes live media
        Runnable s3Cleanup = () -> {
            if (profileUrl != null && !profileUrl.isBlank()) {
                s3Service.deleteProfileObjectByUrl(profileUrl);
            }
            for (String photoUrl : photoUrls) {
                s3Service.deletePhotoObjectByUrl(photoUrl);
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    s3Cleanup.run();
                }
            });
        } else {
            s3Cleanup.run();
        }
    }

    private String blankToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String escapeLikePattern(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private UserProfileResponseDto mapToDto(User user, boolean includePrivateFields) {
        return UserProfileResponseDto.builder()
                .id(user.getId())
                .email(includePrivateFields ? user.getEmail() : null)
                .username(user.getUsername())
                .name(user.getName())
                .mobileNumber(includePrivateFields ? user.getMobileNumber() : null)
                .locale(user.getLocale())
                .pictureUrl(user.getPictureUrl())
                .followerCount(user.getFollowerCount())
                .followingCount(user.getFollowingCount())
                .build();
    }
}
