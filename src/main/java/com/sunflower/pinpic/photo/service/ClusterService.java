package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.common.exception.ConflictException;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClusterService {

    private final ClusterRepository clusterRepository;
    private final PhotoRepository photoRepository;
    private final UserRepository userRepository;
    private final ClusterIntegrityHelper clusterIntegrityHelper;
    private final EntityManager entityManager;

    @Transactional
    public ClusterDto saveOrUpdateCluster(ClusterDto dto, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        // Acquire advisory lock BEFORE reading any cluster/photo state
        acquireUserSyncLock(user.getId());

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Cluster cluster;

        if (dto.getClusterId() != null) {
            cluster = clusterRepository.findById(dto.getClusterId()).orElse(null);
            if (cluster != null) {
                if (!user.getId().equals(cluster.getUserId())) {
                    throw new AccessDeniedException("Unauthorized to modify this cluster");
                }
                if (cluster.getDeletedAt() != null) {
                    throw new ConflictException("Cannot modify a deleted cluster: " + dto.getClusterId());
                }
                if (dto.getThumbnailPhotoId() != null) {
                    validateThumbnailPhotoOwnership(dto.getThumbnailPhotoId(), user.getId(), cluster.getClusterId());
                    cluster.setThumbnailPhotoId(dto.getThumbnailPhotoId());
                }
                if (dto.getLocation() != null) {
                    cluster.setLocation(dto.getLocation());
                }
                cluster.setLastModifiedDeviceId(null);
                cluster.setUpdatedAt(now);
                Cluster saved = clusterRepository.save(cluster);
                clusterIntegrityHelper.recalculateClusters(Set.of(saved.getClusterId()), user.getId(), now);
                return mapToDto(clusterRepository.findById(saved.getClusterId()).orElse(saved));
            }
        }

        if (dto.getThumbnailPhotoId() != null) {
            validateThumbnailPhotoOwnership(dto.getThumbnailPhotoId(), user.getId(), null);
        }

        cluster = Cluster.builder()
                .userId(user.getId())
                .location(dto.getLocation())
                .thumbnailPhotoId(dto.getThumbnailPhotoId())
                .photoCount(0)
                .publicPhotoCount(0)
                .privatePhotoCount(0)
                .visibility(com.sunflower.pinpic.photo.entity.Visibility.PRIVATE)
                .lastModifiedDeviceId(null)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return mapToDto(clusterRepository.save(cluster));
    }

    public List<ClusterDto> getUserClusters(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        return clusterRepository.findByUserIdAndDeletedAtIsNull(user.getId())
                .stream()
                .filter(c -> c.getPhotoCount() != null && c.getPhotoCount() > 0)
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public void deleteCluster(Long clusterId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        // Acquire advisory lock BEFORE reading any cluster/photo state
        acquireUserSyncLock(user.getId());

        Cluster cluster = clusterRepository.findById(clusterId)
                .orElseThrow(() -> new ResourceNotFoundException("Cluster not found: " + clusterId));

        if (!user.getId().equals(cluster.getUserId())) {
            throw new AccessDeniedException("Unauthorized to delete this cluster");
        }

        if (cluster.getDeletedAt() != null) {
            return;
        }

        if (clusterIntegrityHelper.hasActivePhotos(clusterId, user.getId())) {
            throw new ConflictException("Cannot delete cluster while it still contains active photos");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        cluster.setDeletedAt(now);
        cluster.setPhotoCount(0);
        cluster.setPublicPhotoCount(0);
        cluster.setPrivatePhotoCount(0);
        cluster.setThumbnailPhotoId(null);
        cluster.setVisibility(com.sunflower.pinpic.photo.entity.Visibility.PRIVATE);
        cluster.setLastModifiedDeviceId(null);
        cluster.setUpdatedAt(now);
        clusterRepository.save(cluster);
    }

    private void validateThumbnailPhotoOwnership(Long thumbnailPhotoId, Long userId, Long clusterId) {
        Photo thumb = photoRepository.findById(thumbnailPhotoId)
                .orElseThrow(() -> new ResourceNotFoundException("Thumbnail photo not found: " + thumbnailPhotoId));
        if (!userId.equals(thumb.getUserId())) {
            throw new AccessDeniedException("Unauthorized to use thumbnail photo: " + thumbnailPhotoId);
        }
        if (thumb.getDeletedAt() != null) {
            throw new ConflictException("Cannot use a deleted photo as cluster thumbnail: " + thumbnailPhotoId);
        }
        if (clusterId != null && thumb.getClusterId() != null && !Objects.equals(clusterId, thumb.getClusterId())) {
            throw new ConflictException("Thumbnail photo does not belong to cluster: " + clusterId);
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
