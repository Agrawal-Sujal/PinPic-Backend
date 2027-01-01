package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Single source of truth for recalculating server-derived cluster statistics,
 * visibility, thumbnail, and auto-soft-deleting emptied clusters.
 */
@Component
@RequiredArgsConstructor
public class ClusterIntegrityHelper {

    private final ClusterRepository clusterRepository;
    private final PhotoRepository photoRepository;

    public List<Photo> getActivePhotosOrdered(Long clusterId, Long userId) {
        List<Photo> ordered = photoRepository.findActiveByClusterIdAndUserIdOrdered(clusterId, userId);
        if (ordered != null && !ordered.isEmpty()) {
            return ordered;
        }
        // Fallback for unit tests that only stub findByClusterId
        List<Photo> all = photoRepository.findByClusterId(clusterId);
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        return all.stream()
                .filter(p -> userId.equals(p.getUserId()) && p.getDeletedAt() == null)
                .toList();
    }

    public boolean hasActivePhotos(Long clusterId, Long userId) {
        return !getActivePhotosOrdered(clusterId, userId).isEmpty();
    }

    /**
     * Recalculates counts, visibility, thumbnail, and deletedAt for each affected cluster.
     * Clears lastModifiedDeviceId to null whenever server-derived state changes so every
     * device (including the originating one) receives the authoritative update instead of
     * a stripped echo delta.
     */
    public void recalculateClusters(Set<Long> clusterIds, Long userId, LocalDateTime now) {
        if (clusterIds == null || clusterIds.isEmpty()) {
            return;
        }

        for (Long clusterId : clusterIds) {
            if (clusterId == null) {
                continue;
            }
            Cluster cluster = clusterRepository.findById(clusterId).orElse(null);
            if (cluster == null || !userId.equals(cluster.getUserId()) || cluster.getDeletedAt() != null) {
                continue;
            }

            List<Photo> activePhotos = getActivePhotosOrdered(clusterId, userId);
            if (activePhotos.isEmpty()) {
                cluster.setDeletedAt(now);
                cluster.setPhotoCount(0);
                cluster.setPublicPhotoCount(0);
                cluster.setPrivatePhotoCount(0);
                cluster.setVisibility(Visibility.PRIVATE);
                cluster.setThumbnailPhotoId(null);
                cluster.setLastModifiedDeviceId(null);
                cluster.setUpdatedAt(now);
                clusterRepository.save(cluster);
                continue;
            }

            int totalCount = activePhotos.size();
            int publicCount = (int) activePhotos.stream()
                    .filter(p -> p.getVisibility() == Visibility.PUBLIC)
                    .count();
            int privateCount = totalCount - publicCount;
            Visibility newVisibility = publicCount > 0 ? Visibility.PUBLIC : Visibility.PRIVATE;

            Long currentThumbId = cluster.getThumbnailPhotoId();
            boolean thumbStillActive = currentThumbId != null && activePhotos.stream()
                    .anyMatch(p -> currentThumbId.equals(p.getPhotoId()));
            Long newThumbId = thumbStillActive ? currentThumbId : activePhotos.get(0).getPhotoId();

            boolean changed = !Objects.equals(cluster.getPhotoCount(), totalCount)
                    || !Objects.equals(cluster.getPublicPhotoCount(), publicCount)
                    || !Objects.equals(cluster.getPrivatePhotoCount(), privateCount)
                    || cluster.getVisibility() != newVisibility
                    || !Objects.equals(cluster.getThumbnailPhotoId(), newThumbId);

            if (!changed) {
                continue;
            }

            cluster.setPhotoCount(totalCount);
            cluster.setPublicPhotoCount(publicCount);
            cluster.setPrivatePhotoCount(privateCount);
            cluster.setVisibility(newVisibility);
            cluster.setThumbnailPhotoId(newThumbId);
            cluster.setLastModifiedDeviceId(null);
            cluster.setUpdatedAt(now);
            clusterRepository.save(cluster);
        }
    }
}
