package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.photo.dto.ClusterDto;
import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClusterService {

    private final ClusterRepository clusterRepository;
    private final PhotoRepository photoRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;

    @Transactional
    public ClusterDto saveOrUpdateCluster(ClusterDto dto, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        LocalDateTime now = LocalDateTime.now();
        Cluster cluster;

        if (dto.getClusterId() != null) {
            cluster = clusterRepository.findById(dto.getClusterId()).orElse(null);
            if (cluster != null) {
                if (!user.getId().equals(cluster.getUserId())) {
                    throw new AccessDeniedException("Unauthorized to modify this cluster");
                }
                if (dto.getThumbnailPhotoId() != null) {
                    validateThumbnailPhotoOwnership(dto.getThumbnailPhotoId(), user.getId());
                }
                acquireUserSyncLock(user.getId());
                cluster.setLocation(dto.getLocation());
                cluster.setThumbnailPhotoId(dto.getThumbnailPhotoId());
                cluster.setPhotoCount(dto.getPhotoCount() != null ? dto.getPhotoCount() : cluster.getPhotoCount());
                if (dto.getPublicPhotoCount() != null) cluster.setPublicPhotoCount(dto.getPublicPhotoCount());
                if (dto.getPrivatePhotoCount() != null) cluster.setPrivatePhotoCount(dto.getPrivatePhotoCount());
                if (dto.getVisibility() != null) {
                    cluster.setVisibility(dto.getVisibility());
                } else {
                    cluster.updateVisibility();
                }
                cluster.setUpdatedAt(now);
                return mapToDto(clusterRepository.save(cluster));
            }
        }

        if (dto.getThumbnailPhotoId() != null) {
            validateThumbnailPhotoOwnership(dto.getThumbnailPhotoId(), user.getId());
        }

        acquireUserSyncLock(user.getId());

        cluster = Cluster.builder()
                .userId(user.getId())
                .location(dto.getLocation())
                .thumbnailPhotoId(dto.getThumbnailPhotoId())
                .photoCount(dto.getPhotoCount() != null ? dto.getPhotoCount() : 0)
                .publicPhotoCount(dto.getPublicPhotoCount() != null ? dto.getPublicPhotoCount() : 0)
                .privatePhotoCount(dto.getPrivatePhotoCount() != null ? dto.getPrivatePhotoCount() : 0)
                .visibility(dto.getVisibility())
                .createdAt(now)
                .updatedAt(now)
                .build();

        if (cluster.getVisibility() == null) {
            cluster.updateVisibility();
        }

        return mapToDto(clusterRepository.save(cluster));
    }

    public List<ClusterDto> getUserClusters(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        return clusterRepository.findByUserIdAndDeletedAtIsNull(user.getId())
                .stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public void deleteCluster(Long clusterId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        Cluster cluster = clusterRepository.findById(clusterId)
                .orElseThrow(() -> new ResourceNotFoundException("Cluster not found: " + clusterId));

        if (!user.getId().equals(cluster.getUserId())) {
            throw new AccessDeniedException("Unauthorized to delete this cluster");
        }

        if (cluster.getDeletedAt() != null) {
            return;
        }

        acquireUserSyncLock(user.getId());

        LocalDateTime now = LocalDateTime.now();
        cluster.setDeletedAt(now);
        cluster.setUpdatedAt(now);
        clusterRepository.save(cluster);
    }

    private void validateThumbnailPhotoOwnership(Long thumbnailPhotoId, Long userId) {
        Photo thumb = photoRepository.findById(thumbnailPhotoId)
                .orElseThrow(() -> new ResourceNotFoundException("Thumbnail photo not found: " + thumbnailPhotoId));
        if (!userId.equals(thumb.getUserId())) {
            throw new AccessDeniedException("Unauthorized to use thumbnail photo: " + thumbnailPhotoId);
        }
    }

    private void acquireUserSyncLock(Long userId) {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))")
                .setParameter("lockKey", String.valueOf(userId))
                .getSingleResult();
    }

    private ClusterDto mapToDto(Cluster cluster) {
        return ClusterDto.builder()
                .clusterId(cluster.getClusterId())
                .userId(cluster.getUserId())
                .location(cluster.getLocation())
                .thumbnailPhotoId(cluster.getThumbnailPhotoId())
                .photoCount(cluster.getPhotoCount())
                .visibility(cluster.getVisibility())
                .publicPhotoCount(cluster.getPublicPhotoCount())
                .privatePhotoCount(cluster.getPrivatePhotoCount())
                .createdAt(cluster.getCreatedAt())
                .updatedAt(cluster.getUpdatedAt())
                .build();
    }
}
