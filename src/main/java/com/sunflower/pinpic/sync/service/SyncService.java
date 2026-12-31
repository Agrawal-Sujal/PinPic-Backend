package com.sunflower.pinpic.sync.service;

import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.device.repository.DeviceRepository;
import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Location;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.sync.dto.*;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository.SyncDeltaEntry;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SyncService {

    static final int DEFAULT_PULL_LIMIT = 200;
    static final int MAX_PULL_LIMIT = 500;

    private final UserRepository userRepository;
    private final ClusterRepository clusterRepository;
    private final PhotoRepository photoRepository;
    private final SyncDeltaRepository syncDeltaRepository;
    private final DeviceRepository deviceRepository;
    private final jakarta.persistence.EntityManager entityManager;

    @Transactional
    public SyncPushResponseDto pushMutations(SyncPushRequestDto request, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        String deviceId = request.getDeviceId();
        Long parsedDeviceId = parseLongOrNull(deviceId);
        if (parsedDeviceId != null) {
            deviceRepository.findById(parsedDeviceId).ifPresent(device -> {
                if (!user.getId().equals(device.getUserId())) {
                    throw new AccessDeniedException("Unauthorized to use device " + parsedDeviceId);
                }
                device.setLastSeenAt(Instant.now().toString());
                deviceRepository.save(device);
            });
        }

        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))")
                .setParameter("lockKey", String.valueOf(user.getId()))
                .getSingleResult();

        LocalDateTime now = LocalDateTime.now();
        List<SyncIdMappingDto> clusterIdMappings = new ArrayList<>();
        List<SyncIdMappingDto> photoIdMappings = new ArrayList<>();
        Map<String, Long> localClusterIdToGlobalId = new HashMap<>();
        Set<Long> affectedClusterIds = new LinkedHashSet<>();

        // 1. Process Clusters
        if (request.getClusters() != null) {
            for (ClusterSyncDto dto : request.getClusters()) {
                Long clusterId = dto.getGlobalClusterId();
                boolean isDelete = Boolean.TRUE.equals(dto.getIsDeleted());

                Cluster cluster = (clusterId != null)
                        ? clusterRepository.findById(clusterId).orElse(null)
                        : null;
                boolean generatedNewId = (cluster == null);
                if (cluster != null) {
                    if (!user.getId().equals(cluster.getUserId())) {
                        throw new AccessDeniedException("Unauthorized to modify cluster " + clusterId);
                    }
                    // Never resurrect soft-deleted clusters or overwrite existing tombstones
                    if (cluster.getDeletedAt() != null) {
                        continue;
                    }
                    // Reject stale non-delete edits based on an older revision
                    if (!isDelete && isStaleRevision(dto.getRevision(), cluster.getRevision())) {
                        continue;
                    }
                } else {
                    // Never insert a tombstone row for a non-existent or unsynced cluster
                    if (isDelete) {
                        continue;
                    }
                    cluster = Cluster.builder()
                            .userId(user.getId())
                            .createdAt(now)
                            .build();
                }

                cluster.setLastModifiedDeviceId(deviceId);
                cluster.setUpdatedAt(now);

                if (isDelete) {
                    cluster.setDeletedAt(now);
                } else {
                    if (dto.getLocation() != null) cluster.setLocation(dto.getLocation());
                    if (dto.getThumbnailPhotoGlobalId() != null) {
                        Photo thumb = photoRepository.findById(dto.getThumbnailPhotoGlobalId())
                                .orElseThrow(() -> new ResourceNotFoundException("Thumbnail photo not found: " + dto.getThumbnailPhotoGlobalId()));
                        if (!user.getId().equals(thumb.getUserId())) {
                            throw new AccessDeniedException("Unauthorized to use thumbnail photo " + dto.getThumbnailPhotoGlobalId());
                        }
                        cluster.setThumbnailPhotoId(thumb.getPhotoId());
                    }
                    if (dto.getPhotoCount() != null) cluster.setPhotoCount(dto.getPhotoCount());
                    if (dto.getPublicPhotoCount() != null) cluster.setPublicPhotoCount(dto.getPublicPhotoCount());
                    if (dto.getPrivatePhotoCount() != null) cluster.setPrivatePhotoCount(dto.getPrivatePhotoCount());
                    if (dto.getVisibility() != null) {
                        cluster.setVisibility(dto.getVisibility());
                    } else {
                        cluster.updateVisibility();
                    }
                }
                Cluster savedCluster = clusterRepository.save(cluster);

                if (savedCluster != null && savedCluster.getClusterId() != null
                        && dto.getLocalId() != null && !dto.getLocalId().isBlank()) {
                    localClusterIdToGlobalId.put(dto.getLocalId(), savedCluster.getClusterId());
                    if (generatedNewId) {
                        clusterIdMappings.add(SyncIdMappingDto.builder()
                                .localId(dto.getLocalId())
                                .globalId(savedCluster.getClusterId())
                                .build());
                    }
                }
            }
        }

        // 2. Process Photos
        if (request.getPhotos() != null) {
            for (PhotoSyncDto dto : request.getPhotos()) {
                Long photoId = dto.getGlobalPhotoId();
                boolean isDelete = Boolean.TRUE.equals(dto.getIsDeleted());

                Photo photo = (photoId != null)
                        ? photoRepository.findById(photoId).orElse(null)
                        : null;
                boolean generatedNewId = (photo == null);
                if (photo != null) {
                    if (!user.getId().equals(photo.getUserId())) {
                        throw new AccessDeniedException("Unauthorized to modify photo " + photoId);
                    }
                    // Never resurrect soft-deleted photos or overwrite existing tombstones
                    if (photo.getDeletedAt() != null) {
                        continue;
                    }
                    // Reject stale non-delete edits based on an older revision
                    if (!isDelete && isStaleRevision(dto.getRevision(), photo.getRevision())) {
                        continue;
                    }
                } else {
                    // Never insert a tombstone row for a non-existent or unsynced photo
                    if (isDelete) {
                        continue;
                    }
                    photo = Photo.builder()
                            .userId(user.getId())
                            .uploadedAt(now)
                            .build();
                }

                photo.setLastModifiedDeviceId(deviceId);
                photo.setEditedAt(now);

                if (isDelete) {
                    photo.setDeletedAt(now);
                    if (photo.getClusterId() != null) {
                        affectedClusterIds.add(photo.getClusterId());
                    }
                } else {
                    boolean isNewPhoto = generatedNewId || photo.getPhotoId() == null;

                    if (dto.getName() != null) photo.setName(dto.getName());
                    if (Boolean.TRUE.equals(dto.getClearCluster())) {
                        photo.setClusterId(null);
                    } else if (dto.getGlobalClusterId() != null) {
                        Cluster targetCluster = clusterRepository.findById(dto.getGlobalClusterId())
                                .orElseThrow(() -> new ResourceNotFoundException("Cluster not found: " + dto.getGlobalClusterId()));
                        if (!user.getId().equals(targetCluster.getUserId())) {
                            throw new AccessDeniedException("Unauthorized to assign photo to cluster " + dto.getGlobalClusterId());
                        }
                        photo.setClusterId(targetCluster.getClusterId());
                    } else if (dto.getLocalClusterId() != null && !dto.getLocalClusterId().isBlank()) {
                        Long resolvedClusterId = localClusterIdToGlobalId.get(dto.getLocalClusterId());
                        if (resolvedClusterId != null) {
                            photo.setClusterId(resolvedClusterId);
                        }
                    }
                    if (dto.getPhotoUrl() != null) photo.setPhotoUrl(dto.getPhotoUrl());
                    if (dto.getPreviewUrl() != null) photo.setPreviewUrl(dto.getPreviewUrl());
                    if (dto.getThumbnailUrl() != null) photo.setThumbnailUrl(dto.getThumbnailUrl());

                    // Handle location updates and preserve original location on first edit
                    if (Boolean.TRUE.equals(dto.getClearLocation())) {
                        if (!isNewPhoto && photo.getLocation() != null && !Boolean.TRUE.equals(photo.getIsLocationEdited())) {
                            photo.setOriginalLatitude(photo.getLocation().getLatitude());
                            photo.setOriginalLongitude(photo.getLocation().getLongitude());
                            photo.setOriginalLocationName(photo.getLocation().getLocationName());
                        }
                        if (!isNewPhoto && (photo.getLocation() != null || Boolean.TRUE.equals(dto.getIsLocationEdited()))) {
                            photo.setIsLocationEdited(true);
                        }
                        photo.setLocation(null);
                    } else if (dto.getLocation() != null) {
                        Location oldLoc = photo.getLocation();
                        boolean locChanged = !isNewPhoto && isLocationDifferent(oldLoc, dto.getLocation());
                        if (locChanged && !Boolean.TRUE.equals(photo.getIsLocationEdited())) {
                            photo.setOriginalLatitude(oldLoc != null ? oldLoc.getLatitude() : null);
                            photo.setOriginalLongitude(oldLoc != null ? oldLoc.getLongitude() : null);
                            photo.setOriginalLocationName(oldLoc != null ? oldLoc.getLocationName() : null);
                        }
                        if (locChanged || Boolean.TRUE.equals(dto.getIsLocationEdited())) {
                            photo.setIsLocationEdited(true);
                        }
                        photo.setLocation(dto.getLocation());
                    }

                    // Always allow client-supplied original location snapshot if not yet stored
                    if (Boolean.TRUE.equals(dto.getIsLocationEdited())) {
                        photo.setIsLocationEdited(true);
                        if (photo.getOriginalLatitude() == null && dto.getOriginalLatitude() != null) {
                            photo.setOriginalLatitude(dto.getOriginalLatitude());
                        }
                        if (photo.getOriginalLongitude() == null && dto.getOriginalLongitude() != null) {
                            photo.setOriginalLongitude(dto.getOriginalLongitude());
                        }
                        if (photo.getOriginalLocationName() == null && dto.getOriginalLocationName() != null) {
                            photo.setOriginalLocationName(dto.getOriginalLocationName());
                        }
                    }

                    if (dto.getVisibility() != null) photo.setVisibility(dto.getVisibility());
                    if (dto.getSize() != null) photo.setSize(dto.getSize());
                    if (dto.getPreviewSize() != null) photo.setPreviewSize(dto.getPreviewSize());
                    if (dto.getThumbnailSize() != null) photo.setThumbnailSize(dto.getThumbnailSize());

                    // Handle takenAt updates and preserve original takenAt on first edit
                    if (dto.getTakenAt() != null) {
                        LocalDateTime newTakenAt = parseDateTime(dto.getTakenAt());
                        LocalDateTime oldTakenAt = photo.getTakenAt();
                        boolean dateChanged = !isNewPhoto && isDateTimeDifferent(oldTakenAt, newTakenAt);
                        if (dateChanged && !Boolean.TRUE.equals(photo.getIsDateEdited())) {
                            photo.setOriginalTakenAt(oldTakenAt);
                        }
                        if (dateChanged || Boolean.TRUE.equals(dto.getIsDateEdited())) {
                            photo.setIsDateEdited(true);
                        }
                        photo.setTakenAt(newTakenAt);
                    }
                    if (Boolean.TRUE.equals(dto.getIsDateEdited())) {
                        photo.setIsDateEdited(true);
                        if (photo.getOriginalTakenAt() == null && dto.getOriginalTakenAt() != null) {
                            photo.setOriginalTakenAt(parseDateTime(dto.getOriginalTakenAt()));
                        }
                    }
                }
                Photo savedPhoto = photoRepository.save(photo);

                if (generatedNewId && savedPhoto != null && savedPhoto.getPhotoId() != null
                        && dto.getLocalId() != null && !dto.getLocalId().isBlank()) {
                    photoIdMappings.add(SyncIdMappingDto.builder()
                            .localId(dto.getLocalId())
                            .globalId(savedPhoto.getPhotoId())
                            .build());
                }
            }
        }

        recalculateClusterCounts(affectedClusterIds, user.getId(), deviceId, now);

        return SyncPushResponseDto.builder()
                .status("SUCCESS")
                .message("Mutations pushed successfully")
                .clusterIdMappings(clusterIdMappings)
                .photoIdMappings(photoIdMappings)
                .build();
    }

    private boolean isStaleRevision(Long incomingRevision, Long currentRevision) {
        return incomingRevision != null && currentRevision != null && incomingRevision < currentRevision;
    }

    private void recalculateClusterCounts(Set<Long> clusterIds, Long userId, String deviceId, LocalDateTime now) {
        if (clusterIds == null || clusterIds.isEmpty()) {
            return;
        }
        for (Long clusterId : clusterIds) {
            Cluster cluster = clusterRepository.findById(clusterId).orElse(null);
            if (cluster == null || !userId.equals(cluster.getUserId()) || cluster.getDeletedAt() != null) {
                continue;
            }
            List<Photo> activePhotos = photoRepository.findByClusterId(clusterId).stream()
                    .filter(p -> userId.equals(p.getUserId()) && p.getDeletedAt() == null)
                    .toList();

            int totalCount = activePhotos.size();
            int publicCount = (int) activePhotos.stream()
                    .filter(p -> p.getVisibility() == Visibility.PUBLIC)
                    .count();
            int privateCount = totalCount - publicCount;

            cluster.setPhotoCount(totalCount);
            cluster.setPublicPhotoCount(publicCount);
            cluster.setPrivatePhotoCount(privateCount);
            cluster.updateVisibility();

            Long currentThumbId = cluster.getThumbnailPhotoId();
            boolean thumbStillActive = currentThumbId != null && activePhotos.stream()
                    .anyMatch(p -> currentThumbId.equals(p.getPhotoId()));
            if (!thumbStillActive) {
                cluster.setThumbnailPhotoId(activePhotos.isEmpty() ? null : activePhotos.get(0).getPhotoId());
            }

            cluster.setLastModifiedDeviceId(deviceId);
            cluster.setUpdatedAt(now);
            clusterRepository.save(cluster);
        }
    }

    @Transactional(readOnly = true)
    public DeltaSyncPullResponseDto pullDeltas(String userEmail, String requestingDeviceId, Long cursor, int limit) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        long sinceCursor = (cursor != null && cursor > 0L) ? cursor : 0L;
        int pageSize = (limit > 0) ? Math.min(limit, MAX_PULL_LIMIT) : DEFAULT_PULL_LIMIT;

        List<SyncDeltaEntry> fetchedEntries = syncDeltaRepository.findDeltasAfterRevision(
                user.getId(), sinceCursor, pageSize + 1);

        boolean hasMore = fetchedEntries.size() > pageSize;
        List<SyncDeltaEntry> pageEntries = hasMore ? fetchedEntries.subList(0, pageSize) : fetchedEntries;

        List<Long> clusterIds = new ArrayList<>();
        List<Long> photoIds = new ArrayList<>();
        for (SyncDeltaEntry entry : pageEntries) {
            if (SyncDeltaRepository.ENTITY_CLUSTER.equals(entry.entityType())) {
                clusterIds.add(entry.entityId());
            } else if (SyncDeltaRepository.ENTITY_PHOTO.equals(entry.entityType())) {
                photoIds.add(entry.entityId());
            }
        }

        List<Cluster> clusters = List.of();
        if (!clusterIds.isEmpty()) {
            Map<Long, Cluster> clustersById = clusterRepository.findAllById(clusterIds).stream()
                    .collect(Collectors.toMap(Cluster::getClusterId, Function.identity()));
            clusters = clusterIds.stream()
                    .map(clustersById::get)
                    .filter(Objects::nonNull)
                    .toList();
        }

        List<Photo> photos = List.of();
        if (!photoIds.isEmpty()) {
            Map<Long, Photo> photosById = photoRepository.findAllById(photoIds).stream()
                    .collect(Collectors.toMap(Photo::getPhotoId, Function.identity()));
            photos = photoIds.stream()
                    .map(photosById::get)
                    .filter(Objects::nonNull)
                    .toList();
        }

        long nextCursor = pageEntries.isEmpty()
                ? sinceCursor
                : Math.max(sinceCursor, pageEntries.get(pageEntries.size() - 1).revision());

        List<ClusterDeltaDto> clusterDtos = clusters.stream().map(c -> {
            boolean isEcho = requestingDeviceId != null && requestingDeviceId.equals(c.getLastModifiedDeviceId());
            boolean isDeleted = c.getDeletedAt() != null;

            if (isEcho) {
                return ClusterDeltaDto.builder()
                        .clusterId(c.getClusterId())
                        .revision(c.getRevision())
                        .isEcho(true)
                        .isDeleted(isDeleted)
                        .build();
            }

            return ClusterDeltaDto.builder()
                    .clusterId(c.getClusterId())
                    .revision(c.getRevision())
                    .isEcho(false)
                    .isDeleted(isDeleted)
                    .location(c.getLocation())
                    .thumbnailPhotoId(c.getThumbnailPhotoId())
                    .photoCount(c.getPhotoCount())
                    .visibility(c.getVisibility())
                    .publicPhotoCount(c.getPublicPhotoCount())
                    .privatePhotoCount(c.getPrivatePhotoCount())
                    .build();
        }).toList();

        List<PhotoDeltaDto> photoDtos = photos.stream().map(p -> {
            boolean isEcho = requestingDeviceId != null && requestingDeviceId.equals(p.getLastModifiedDeviceId());
            boolean isDeleted = p.getDeletedAt() != null;

            if (isEcho) {
                return PhotoDeltaDto.builder()
                        .photoId(p.getPhotoId())
                        .revision(p.getRevision())
                        .isEcho(true)
                        .isDeleted(isDeleted)
                        .build();
            }

            return PhotoDeltaDto.builder()
                    .photoId(p.getPhotoId())
                    .revision(p.getRevision())
                    .isEcho(false)
                    .isDeleted(isDeleted)
                    .clusterId(p.getClusterId())
                    .name(p.getName())
                    .photoUrl(isDeleted ? null : p.getPhotoUrl())
                    .previewUrl(isDeleted ? null : p.getPreviewUrl())
                    .thumbnailUrl(isDeleted ? null : p.getThumbnailUrl())
                    .takenAt(p.getTakenAt() != null ? p.getTakenAt().toString() : null)
                    .editedAt(p.getEditedAt() != null ? p.getEditedAt().toString() : null)
                    .location(p.getLocation())
                    .isLocationEdited(Boolean.TRUE.equals(p.getIsLocationEdited()))
                    .isDateEdited(Boolean.TRUE.equals(p.getIsDateEdited()))
                    .originalLatitude(p.getOriginalLatitude())
                    .originalLongitude(p.getOriginalLongitude())
                    .originalLocationName(p.getOriginalLocationName())
                    .originalTakenAt(p.getOriginalTakenAt() != null ? p.getOriginalTakenAt().toString() : null)
                    .visibility(p.getVisibility())
                    .size(p.getSize())
                    .previewSize(p.getPreviewSize())
                    .thumbnailSize(p.getThumbnailSize())
                    .build();
        }).toList();

        return DeltaSyncPullResponseDto.builder()
                .clusters(clusterDtos)
                .photos(photoDtos)
                .nextCursor(nextCursor)
                .hasMore(hasMore)
                .resetRequired(false)
                .build();
    }

    private boolean isLocationDifferent(Location a, Location b) {
        if (a == null && b == null) return false;
        if (a == null || b == null) return true;
        if (!doubleEquals(a.getLatitude(), b.getLatitude())) return true;
        if (!doubleEquals(a.getLongitude(), b.getLongitude())) return true;
        String nameA = a.getLocationName() != null ? a.getLocationName().trim() : "";
        String nameB = b.getLocationName() != null ? b.getLocationName().trim() : "";
        return !nameA.equals(nameB);
    }

    private boolean doubleEquals(Double a, Double b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return Math.abs(a - b) < 1e-6;
    }

    private boolean isDateTimeDifferent(LocalDateTime a, LocalDateTime b) {
        if (a == null && b == null) return false;
        if (a == null || b == null) return true;
        return Math.abs(java.time.Duration.between(a, b).getSeconds()) >= 1;
    }

    private Long parseLongOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    LocalDateTime parseDateTime(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) {
            return null;
        }
        String trimmed = dateStr.trim();
        try {
            return OffsetDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(trimmed).atZone(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDate.parse(trimmed).atStartOfDay();
        } catch (DateTimeParseException ignored) {
        }
        throw new IllegalArgumentException("Invalid date/time format: " + trimmed);
    }
}

