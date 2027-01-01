package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.photo.dto.InitiateUploadRequestDto;
import com.sunflower.pinpic.photo.dto.PhotoInitiateUploadResponseDto;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.storage.S3Service;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class PhotoService {

    @Autowired
    private PhotoRepository photoRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private S3Service s3Service;

    @Autowired
    private ClusterIntegrityHelper clusterIntegrityHelper;

    @Autowired
    private EntityManager entityManager;

    public PhotoInitiateUploadResponseDto initiateUpload(InitiateUploadRequestDto request, Long userId) {
        String rawName = request != null ? request.getName() : null;
        String extension = S3Service.extractAllowedImageExtension(rawName);
        String baseName = S3Service.sanitizeBaseName(rawName);
        String uniqueId = UUID.randomUUID().toString();

        // Three S3 object keys grouped under a shared UUID
        String originalKey = userId + "/original/" + uniqueId + "_" + baseName + "." + extension;
        String previewKey = userId + "/preview/" + uniqueId + "_" + baseName + ".webp";
        String thumbnailKey = userId + "/thumbnail/" + uniqueId + "_" + baseName + ".webp";

        String presignedUrl = s3Service.getUploadPresignedUrl(originalKey);
        String photoUrl = s3Service.getPublicUrlForPhoto(originalKey);

        String previewPresignedUrl = s3Service.getUploadPresignedUrl(previewKey);
        String previewUrl = s3Service.getPublicUrlForPhoto(previewKey);

        String thumbnailPresignedUrl = s3Service.getUploadPresignedUrl(thumbnailKey);
        String thumbnailUrl = s3Service.getPublicUrlForPhoto(thumbnailKey);

        return new PhotoInitiateUploadResponseDto(
                photoUrl,
                presignedUrl,
                previewUrl,
                previewPresignedUrl,
                thumbnailUrl,
                thumbnailPresignedUrl
        );
    }

    @Transactional
    public void deletePhoto(Long photoId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        acquireUserSyncLock(user.getId());

        Photo photo = photoRepository.findById(photoId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found: " + photoId));

        if (!user.getId().equals(photo.getUserId())) {
            throw new AccessDeniedException("Unauthorized to delete this photo");
        }

        if (photo.getDeletedAt() != null) {
            return;
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        photo.setDeletedAt(now);
        photo.setEditedAt(now);
        photo.setLastModifiedDeviceId(null);
        photoRepository.save(photo);

        if (photo.getClusterId() != null) {
            clusterIntegrityHelper.recalculateClusters(Set.of(photo.getClusterId()), user.getId(), now);
        }
    }

    @Transactional
    public void deletePhotos(List<Long> photoIds, String userEmail) {
        if (photoIds == null || photoIds.isEmpty()) return;

        List<Long> validIds = photoIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (validIds.isEmpty()) return;

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        acquireUserSyncLock(user.getId());

        List<Photo> photos = photoRepository.findAllById(validIds);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<Photo> toDelete = new ArrayList<>();
        Set<Long> affectedClusterIds = new LinkedHashSet<>();
        for (Photo photo : photos) {
            if (user.getId().equals(photo.getUserId()) && photo.getDeletedAt() == null) {
                photo.setDeletedAt(now);
                photo.setEditedAt(now);
                photo.setLastModifiedDeviceId(null);
                toDelete.add(photo);
                if (photo.getClusterId() != null) {
                    affectedClusterIds.add(photo.getClusterId());
                }
            }
        }
        if (!toDelete.isEmpty()) {
            photoRepository.saveAll(toDelete);
            clusterIntegrityHelper.recalculateClusters(affectedClusterIds, user.getId(), now);
        }
    }

    private void acquireUserSyncLock(Long userId) {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))")
                .setParameter("lockKey", String.valueOf(userId))
                .getSingleResult();
    }
}
