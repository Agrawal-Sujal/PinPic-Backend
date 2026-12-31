package com.sunflower.pinpic.user.service.impl;

import com.sunflower.pinpic.common.exception.ConflictException;
import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.photo.dto.InitiateUploadResponseDto;
import com.sunflower.pinpic.photo.dto.UserClusterResponseDto;
import com.sunflower.pinpic.photo.dto.UserPhotoResponseDto;
import com.sunflower.pinpic.photo.entity.Cluster;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

        return users.stream().map(user -> {
            UserProfileResponseDto dto = mapToDto(user, false);
            if (currentUser != null) {
                dto.setIsFollowing(followerRepository.existsByFollowerIdAndFollowingId(currentUser.getId(), user.getId()));
            } else {
                dto.setIsFollowing(false);
            }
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

    @Override
    public List<UserPhotoResponseDto> getUserPhotos(String email, Long userId) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Target user not found"));

        List<Visibility> allowedVisibilities = new ArrayList<>();
        allowedVisibilities.add(Visibility.PUBLIC);

        if (currentUser.getId().equals(userId)) {
            allowedVisibilities.add(Visibility.PRIVATE);
        }

        List<Photo> photos = photoRepository.findVisiblePhotosForUser(userId, allowedVisibilities);

        // Sort descending by takenAt, then uploadedAt
        photos.sort((p1, p2) -> {
            LocalDateTime t1 = p1.getTakenAt() != null ? p1.getTakenAt() : p1.getUploadedAt();
            LocalDateTime t2 = p2.getTakenAt() != null ? p2.getTakenAt() : p2.getUploadedAt();
            if (t1 == null && t2 == null) return 0;
            if (t1 == null) return 1;
            if (t2 == null) return -1;
            return t2.compareTo(t1);
        });

        return photos.stream().map(photo -> UserPhotoResponseDto.builder()
                .photoId(photo.getPhotoId())
                .userId(photo.getUserId())
                .clusterId(photo.getClusterId())
                .location(photo.getLocation())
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
                .build()).collect(Collectors.toList());
    }

    @Override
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
        List<UserClusterResponseDto> result = new ArrayList<>();
        Set<Long> processedClusterIds = new HashSet<>();

        for (Cluster cluster : clusters) {
            processedClusterIds.add(cluster.getClusterId());

            List<Photo> clusterPhotos = photoRepository.findByClusterId(cluster.getClusterId());
            List<Photo> visiblePhotos = clusterPhotos.stream()
                    .filter(p -> userId.equals(p.getUserId()))
                    .filter(p -> p.getDeletedAt() == null)
                    .filter(p -> p.getVisibility() != null && allowedVisibilities.contains(p.getVisibility()))
                    .sorted((p1, p2) -> {
                        LocalDateTime t1 = p1.getTakenAt() != null ? p1.getTakenAt() : p1.getUploadedAt();
                        LocalDateTime t2 = p2.getTakenAt() != null ? p2.getTakenAt() : p2.getUploadedAt();
                        if (t1 == null && t2 == null) return 0;
                        if (t1 == null) return 1;
                        if (t2 == null) return -1;
                        return t2.compareTo(t1);
                    })
                    .collect(Collectors.toList());

            if (visiblePhotos.isEmpty()) {
                continue;
            }

            List<UserPhotoResponseDto> photoDtos = visiblePhotos.stream().map(photo ->
                    UserPhotoResponseDto.builder()
                            .photoId(photo.getPhotoId())
                            .userId(photo.getUserId())
                            .clusterId(photo.getClusterId() != null ? photo.getClusterId() : cluster.getClusterId())
                            .location(photo.getLocation() != null ? photo.getLocation() : cluster.getLocation())
                            .name(photo.getName())
                            .photoUrl(photo.getPhotoUrl())
                            .previewUrl(photo.getPreviewUrl())
                            .thumbnailUrl(photo.getThumbnailUrl())
                            .visibility(photo.getVisibility() != null ? photo.getVisibility().name() : null)
                            .takenAt(photo.getTakenAt() != null ? photo.getTakenAt().toString() : null)
                            .build()
            ).collect(Collectors.toList());

            Long thumbnailPhotoId = null;
            String thumbnailUrl = null;
            if (cluster.getThumbnailPhotoId() != null) {
                Photo thumb = photoRepository.findById(cluster.getThumbnailPhotoId()).orElse(null);
                if (thumb != null
                        && userId.equals(thumb.getUserId())
                        && thumb.getDeletedAt() == null
                        && thumb.getVisibility() != null
                        && allowedVisibilities.contains(thumb.getVisibility())) {
                    thumbnailPhotoId = thumb.getPhotoId();
                    thumbnailUrl = thumb.getThumbnailUrl();
                }
            }
            if (thumbnailUrl == null && !photoDtos.isEmpty()) {
                thumbnailPhotoId = photoDtos.get(0).getPhotoId();
                thumbnailUrl = photoDtos.get(0).getThumbnailUrl();
            }

            result.add(UserClusterResponseDto.builder()
                    .clusterId(String.valueOf(cluster.getClusterId()))
                    .userId(cluster.getUserId())
                    .location(cluster.getLocation())
                    .thumbnailPhotoId(thumbnailPhotoId)
                    .thumbnailUrl(thumbnailUrl)
                    .photoCount(photoDtos.size())
                    .visibility(cluster.getVisibility() != null ? cluster.getVisibility() : cluster.calculateVisibility())
                    .photos(photoDtos)
                    .build());
        }

        // Include any geo-tagged photos not in a named cluster
        List<Photo> allVisibleUserPhotos = photoRepository.findVisiblePhotosForUser(userId, allowedVisibilities);
        for (Photo p : allVisibleUserPhotos) {
            if (p.getLocation() != null && p.getLocation().getLatitude() != null && p.getLocation().getLongitude() != null) {
                if (p.getClusterId() == null || !processedClusterIds.contains(p.getClusterId())) {
                    UserPhotoResponseDto photoDto = UserPhotoResponseDto.builder()
                            .photoId(p.getPhotoId())
                            .userId(p.getUserId())
                            .clusterId(p.getClusterId())
                            .location(p.getLocation())
                            .name(p.getName())
                            .photoUrl(p.getPhotoUrl())
                            .previewUrl(p.getPreviewUrl())
                            .thumbnailUrl(p.getThumbnailUrl())
                            .visibility(p.getVisibility() != null ? p.getVisibility().name() : null)
                            .takenAt(p.getTakenAt() != null ? p.getTakenAt().toString() : null)
                            .build();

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
