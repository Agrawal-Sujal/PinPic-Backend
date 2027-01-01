package com.sunflower.pinpic.sync.service;

import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.device.repository.DeviceRepository;
import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Location;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import com.sunflower.pinpic.photo.repository.ClusterRepository;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.photo.service.ClusterIntegrityHelper;
import com.sunflower.pinpic.sync.dto.*;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository;
import com.sunflower.pinpic.sync.repository.SyncDeltaRepository.SyncDeltaEntry;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    private static final DateTimeFormatter UTC_ISO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

    private final UserRepository userRepository;
    private final ClusterRepository clusterRepository;
    private final PhotoRepository photoRepository;
    private final SyncDeltaRepository syncDeltaRepository;
    private final DeviceRepository deviceRepository;
    private final ClusterIntegrityHelper clusterIntegrityHelper;
    private final jakarta.persistence.EntityManager entityManager;

    @Transactional
    public SyncPushResponseDto pushMutations(SyncPushRequestDto request, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        String rawDeviceId = request.getDeviceId();
        String deviceId = (rawDeviceId != null && !rawDeviceId.isBlank()) ? rawDeviceId.trim() : null;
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

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<SyncIdMappingDto> clusterIdMappings = new ArrayList<>();
        List<SyncIdMappingDto> photoIdMappings = new ArrayList<>();
        List<SyncRejectionDto> rejectedClusters = new ArrayList<>();
        List<SyncRejectionDto> rejectedPhotos = new ArrayList<>();
        Map<String, Long> localClusterIdToGlobalId = new HashMap<>();
        Map<String, Long> localPhotoIdToGlobalId = new HashMap<>();
        Map<Long, String> pendingClusterThumbLocalIds = new LinkedHashMap<>();
        Set<Long> affectedClusterIds = new LinkedHashSet<>();

        // 1. Process Clusters
        if (request.getClusters() != null) {
            for (ClusterSyncDto dto : request.getClusters()) {
                Long clusterId = dto.getGlobalClusterId();
                String localId = normalizeId(dto.getLocalId());
                boolean isDelete = Boolean.TRUE.equals(dto.getIsDeleted());

                Cluster cluster = null;
                boolean generatedNewId = false;

                if (clusterId != null) {
                    cluster = clusterRepository.findById(clusterId).orElse(null);
                    if (cluster == null) {
                        log.warn("Rejecting cluster mutation with unknown globalClusterId={} (localId={})", clusterId, localId);
                        rejectedClusters.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(clusterId)
                                .reason("CLUSTER_NOT_FOUND")
                                .build());
                        continue;
                    }
                    if (!user.getId().equals(cluster.getUserId())) {
                        throw new AccessDeniedException("Unauthorized to modify cluster " + clusterId);
                    }
                    // Always record mapping for known owned cluster so photos in the same batch can reference localId
                    if (localId != null) {
                        localClusterIdToGlobalId.put(localId, cluster.getClusterId());
                    }
                    // Never resurrect soft-deleted clusters or overwrite existing tombstones
                    if (cluster.getDeletedAt() != null) {
                        rejectedClusters.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(clusterId)
                                .reason("CLUSTER_DELETED")
                                .build());
                        continue;
                    }
                    // Reject stale non-delete edits based on an older revision
                    if (!isDelete && isStaleRevision(dto.getRevision(), cluster.getRevision())) {
                        rejectedClusters.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(clusterId)
                                .reason("STALE_REVISION")
                                .build());
                        continue;
                    }
                } else {
                    // Never insert a tombstone row for a non-existent or unsynced cluster
                    if (isDelete) {
                        continue;
                    }
                    // Idempotency lookup for retried offline creates
                    if (deviceId != null && localId != null) {
                        Long batchExistingId = localClusterIdToGlobalId.get(localId);
                        if (batchExistingId != null) {
                            cluster = clusterRepository.findById(batchExistingId).orElse(null);
                        }
                        if (cluster == null) {
                            cluster = clusterRepository
                                    .findByUserIdAndCreatedDeviceIdAndClientLocalId(user.getId(), deviceId, localId)
                                    .orElse(null);
                        }
                    }
                    if (cluster != null) {
                        if (cluster.getDeletedAt() != null) {
                            rejectedClusters.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(cluster.getClusterId())
                                    .reason("CLUSTER_DELETED")
                                    .build());
                            continue;
                        }
                        // Already created earlier (retry/duplicate); return existing mapping
                        if (localId != null) {
                            localClusterIdToGlobalId.put(localId, cluster.getClusterId());
                            clusterIdMappings.add(SyncIdMappingDto.builder()
                                    .localId(localId)
                                    .globalId(cluster.getClusterId())
                                    .revision(cluster.getRevision())
                                    .build());
                        }
                        if (dto.getThumbnailPhotoLocalId() != null && !dto.getThumbnailPhotoLocalId().isBlank()) {
                            pendingClusterThumbLocalIds.put(cluster.getClusterId(), dto.getThumbnailPhotoLocalId().trim());
                        }
                        continue;
                    }
                    generatedNewId = true;
                    cluster = Cluster.builder()
                            .userId(user.getId())
                            .createdDeviceId(deviceId)
                            .clientLocalId(localId)
                            .photoCount(0)
                            .publicPhotoCount(0)
                            .privatePhotoCount(0)
                            .visibility(Visibility.PRIVATE)
                            .createdAt(now)
                            .build();
                }

                if (isDelete) {
                    // Clusters must only be deleted when they have zero active photos
                    if (clusterIntegrityHelper.hasActivePhotos(cluster.getClusterId(), user.getId())) {
                        rejectedClusters.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(cluster.getClusterId())
                                .reason("CLUSTER_NOT_EMPTY")
                                .build());
                        continue;
                    }
                    cluster.setDeletedAt(now);
                    cluster.setPhotoCount(0);
                    cluster.setPublicPhotoCount(0);
                    cluster.setPrivatePhotoCount(0);
                    cluster.setVisibility(Visibility.PRIVATE);
                    cluster.setThumbnailPhotoId(null);
                    cluster.setLastModifiedDeviceId(deviceId);
                    cluster.setUpdatedAt(now);
                } else {
                    cluster.setLastModifiedDeviceId(deviceId);
                    cluster.setUpdatedAt(now);

                    if (dto.getLocation() != null) {
                        cluster.setLocation(dto.getLocation());
                    }
                    if (dto.getThumbnailPhotoGlobalId() != null) {
                        Photo thumb = photoRepository.findById(dto.getThumbnailPhotoGlobalId())
                                .orElseThrow(() -> new ResourceNotFoundException("Thumbnail photo not found: " + dto.getThumbnailPhotoGlobalId()));
                        if (!user.getId().equals(thumb.getUserId())) {
                            throw new AccessDeniedException("Unauthorized to use thumbnail photo " + dto.getThumbnailPhotoGlobalId());
                        }
                        if (thumb.getDeletedAt() != null) {
                            rejectedClusters.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(cluster.getClusterId())
                                    .reason("THUMBNAIL_DELETED")
                                    .build());
                            continue;
                        }
                        if (cluster.getClusterId() != null && thumb.getClusterId() != null
                                && !cluster.getClusterId().equals(thumb.getClusterId())) {
                            rejectedClusters.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(cluster.getClusterId())
                                    .reason("THUMBNAIL_CLUSTER_MISMATCH")
                                    .build());
                            continue;
                        }
                        cluster.setThumbnailPhotoId(thumb.getPhotoId());
                    }
                    // Derived counts & visibility are recalculated server-side after photos are processed.
                    if (generatedNewId) {
                        cluster.setPhotoCount(0);
                        cluster.setPublicPhotoCount(0);
                        cluster.setPrivatePhotoCount(0);
                        cluster.setVisibility(Visibility.PRIVATE);
                    }
                }
                Cluster savedCluster = clusterRepository.save(cluster);

                if (savedCluster != null && savedCluster.getClusterId() != null) {
                    if (!isDelete && dto.getThumbnailPhotoLocalId() != null && !dto.getThumbnailPhotoLocalId().isBlank()) {
                        pendingClusterThumbLocalIds.put(savedCluster.getClusterId(), dto.getThumbnailPhotoLocalId().trim());
                    }
                    if (localId != null) {
                        localClusterIdToGlobalId.put(localId, savedCluster.getClusterId());
                        if (generatedNewId) {
                            clusterIdMappings.add(SyncIdMappingDto.builder()
                                    .localId(localId)
                                    .globalId(savedCluster.getClusterId())
                                    .revision(savedCluster.getRevision())
                                    .build());
                        }
                    }
                }
            }
        }

        // 2. Process Photos
        if (request.getPhotos() != null) {
            for (PhotoSyncDto dto : request.getPhotos()) {
                Long photoId = dto.getGlobalPhotoId();
                String localId = normalizeId(dto.getLocalId());
                boolean isDelete = Boolean.TRUE.equals(dto.getIsDeleted());

                Photo photo = null;
                boolean generatedNewId = false;

                if (photoId != null) {
                    photo = photoRepository.findById(photoId).orElse(null);
                    if (photo == null) {
                        log.warn("Rejecting photo mutation with unknown globalPhotoId={} (localId={})", photoId, localId);
                        rejectedPhotos.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(photoId)
                                .reason("PHOTO_NOT_FOUND")
                                .build());
                        continue;
                    }
                    if (!user.getId().equals(photo.getUserId())) {
                        throw new AccessDeniedException("Unauthorized to modify photo " + photoId);
                    }
                    if (localId != null) {
                        localPhotoIdToGlobalId.put(localId, photo.getPhotoId());
                    }
                    // Never resurrect soft-deleted photos or overwrite existing tombstones
                    if (photo.getDeletedAt() != null) {
                        rejectedPhotos.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(photoId)
                                .reason("PHOTO_DELETED")
                                .build());
                        continue;
                    }
                    // Reject stale non-delete edits based on an older revision
                    if (!isDelete && isStaleRevision(dto.getRevision(), photo.getRevision())) {
                        rejectedPhotos.add(SyncRejectionDto.builder()
                                .localId(localId)
                                .globalId(photoId)
                                .reason("STALE_REVISION")
                                .build());
                        continue;
                    }
                } else {
                    // Never insert a tombstone row for a non-existent or unsynced photo
                    if (isDelete) {
                        continue;
                    }
                    // Idempotency lookup for retried offline creates
                    if (deviceId != null && localId != null) {
                        Long batchExistingId = localPhotoIdToGlobalId.get(localId);
                        if (batchExistingId != null) {
                            photo = photoRepository.findById(batchExistingId).orElse(null);
                        }
                        if (photo == null) {
                            photo = photoRepository
                                    .findByUserIdAndCreatedDeviceIdAndClientLocalId(user.getId(), deviceId, localId)
                                    .orElse(null);
                        }
                    }
                    if (photo != null) {
                        if (photo.getDeletedAt() != null) {
                            rejectedPhotos.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(photo.getPhotoId())
                                    .reason("PHOTO_DELETED")
                                    .build());
                            continue;
                        }
                        if (localId != null) {
                            localPhotoIdToGlobalId.put(localId, photo.getPhotoId());
                            photoIdMappings.add(SyncIdMappingDto.builder()
                                    .localId(localId)
                                    .globalId(photo.getPhotoId())
                                    .revision(photo.getRevision())
                                    .build());
                        }
                        continue;
                    }
                    generatedNewId = true;
                    photo = Photo.builder()
                            .userId(user.getId())
                            .createdDeviceId(deviceId)
                            .clientLocalId(localId)
                            .uploadedAt(now)
                            .build();
                }

                Long previousClusterId = photo.getClusterId();
                Visibility previousVisibility = photo.getVisibility();

                photo.setLastModifiedDeviceId(deviceId);
                photo.setEditedAt(now);

                if (isDelete) {
                    photo.setDeletedAt(now);
                    if (previousClusterId != null) {
                        affectedClusterIds.add(previousClusterId);
                    }
                } else {
                    boolean isNewPhoto = generatedNewId || photo.getPhotoId() == null;

                    if (dto.getName() != null) {
                        photo.setName(dto.getName());
                    }

                    // Resolve cluster assignment
                    if (Boolean.TRUE.equals(dto.getClearCluster()) || Boolean.TRUE.equals(dto.getClearLocation())) {
                        photo.setClusterId(null);
                    } else if (dto.getGlobalClusterId() != null) {
                        Cluster targetCluster = clusterRepository.findById(dto.getGlobalClusterId())
                                .orElseThrow(() -> new ResourceNotFoundException("Cluster not found: " + dto.getGlobalClusterId()));
                        if (!user.getId().equals(targetCluster.getUserId())) {
                            throw new AccessDeniedException("Unauthorized to assign photo to cluster " + dto.getGlobalClusterId());
                        }
                        if (targetCluster.getDeletedAt() != null) {
                            rejectedPhotos.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(photo.getPhotoId())
                                    .reason("TARGET_CLUSTER_DELETED")
                                    .build());
                            continue;
                        }
                        photo.setClusterId(targetCluster.getClusterId());
                    } else if (dto.getLocalClusterId() != null && !dto.getLocalClusterId().isBlank()) {
                        String trimmedLocalClusterId = dto.getLocalClusterId().trim();
                        Long resolvedClusterId = localClusterIdToGlobalId.get(trimmedLocalClusterId);
                        if (resolvedClusterId == null && deviceId != null) {
                            resolvedClusterId = clusterRepository
                                    .findByUserIdAndCreatedDeviceIdAndClientLocalId(user.getId(), deviceId, trimmedLocalClusterId)
                                    .filter(c -> c.getDeletedAt() == null)
                                    .map(Cluster::getClusterId)
                                    .orElse(null);
                        }
                        if (resolvedClusterId == null) {
                            log.warn("Rejecting photo mutation with unresolved localClusterId={} (localId={})", trimmedLocalClusterId, localId);
                            rejectedPhotos.add(SyncRejectionDto.builder()
                                    .localId(localId)
                                    .globalId(photo.getPhotoId())
                                    .reason("LOCAL_CLUSTER_NOT_RESOLVED")
                                    .build());
                            continue;
                        }
                        photo.setClusterId(resolvedClusterId);
                    }

                    if (dto.getPhotoUrl() != null) photo.setPhotoUrl(dto.getPhotoUrl());
                    if (dto.getPreviewUrl() != null) photo.setPreviewUrl(dto.getPreviewUrl());
                    if (dto.getThumbnailUrl() != null) photo.setThumbnailUrl(dto.getThumbnailUrl());

                    // Handle location updates and preserve/reset original location
                    if (Boolean.TRUE.equals(dto.getClearLocation())) {
                        if (!isNewPhoto && photo.getLocation() != null && !Boolean.TRUE.equals(photo.getIsLocationEdited())) {
                            photo.setOriginalLatitude(photo.getLocation().getLatitude());
                            photo.setOriginalLongitude(photo.getLocation().getLongitude());
                            photo.setOriginalLocationName(photo.getLocation().getLocationName());
                        }
                        if (Boolean.FALSE.equals(dto.getIsLocationEdited())) {
                            photo.setIsLocationEdited(false);
                            photo.setOriginalLatitude(null);
                            photo.setOriginalLongitude(null);
                            photo.setOriginalLocationName(null);
                        } else if (!isNewPhoto && (photo.getLocation() != null || Boolean.TRUE.equals(dto.getIsLocationEdited()))) {
                            photo.setIsLocationEdited(true);
                        }
                        photo.setLocation(null);
                    } else if (dto.getLocation() != null) {
                        Location oldLoc = photo.getLocation();
                        boolean locChanged = !isNewPhoto && isLocationDifferent(oldLoc, dto.getLocation());
                        if (Boolean.FALSE.equals(dto.getIsLocationEdited()) && !locChanged) {
                            photo.setIsLocationEdited(false);
                            photo.setOriginalLatitude(null);
                            photo.setOriginalLongitude(null);
                            photo.setOriginalLocationName(null);
                        } else {
                            if (locChanged && !Boolean.TRUE.equals(photo.getIsLocationEdited())) {
                                photo.setOriginalLatitude(oldLoc != null ? oldLoc.getLatitude() : null);
                                photo.setOriginalLongitude(oldLoc != null ? oldLoc.getLongitude() : null);
                                photo.setOriginalLocationName(oldLoc != null ? oldLoc.getLocationName() : null);
                            }
                            if (locChanged || Boolean.TRUE.equals(dto.getIsLocationEdited())) {
                                photo.setIsLocationEdited(true);
                            }
                        }
                        photo.setLocation(dto.getLocation());
                    } else if (Boolean.FALSE.equals(dto.getIsLocationEdited())) {
                        photo.setIsLocationEdited(false);
                        photo.setOriginalLatitude(null);
                        photo.setOriginalLongitude(null);
                        photo.setOriginalLocationName(null);
                    }

                    // Adopt client-supplied original location snapshot atomically only when all server fields are null
                    if (Boolean.TRUE.equals(dto.getIsLocationEdited())
                            && photo.getOriginalLatitude() == null
                            && photo.getOriginalLongitude() == null
                            && photo.getOriginalLocationName() == null
                            && (dto.getOriginalLatitude() != null || dto.getOriginalLongitude() != null || dto.getOriginalLocationName() != null)) {
                        photo.setOriginalLatitude(dto.getOriginalLatitude());
                        photo.setOriginalLongitude(dto.getOriginalLongitude());
                        photo.setOriginalLocationName(dto.getOriginalLocationName());
                    }

                    if (dto.getVisibility() != null) photo.setVisibility(dto.getVisibility());
                    if (dto.getSize() != null) photo.setSize(dto.getSize());
                    if (dto.getPreviewSize() != null) photo.setPreviewSize(dto.getPreviewSize());
                    if (dto.getThumbnailSize() != null) photo.setThumbnailSize(dto.getThumbnailSize());

                    // Handle takenAt updates and preserve/reset original takenAt
                    if (dto.getTakenAt() != null) {
                        LocalDateTime newTakenAt = parseDateTime(dto.getTakenAt());
                        LocalDateTime oldTakenAt = photo.getTakenAt();
                        boolean dateChanged = !isNewPhoto && isDateTimeDifferent(oldTakenAt, newTakenAt);
                        if (Boolean.FALSE.equals(dto.getIsDateEdited()) && !dateChanged) {
                            photo.setIsDateEdited(false);
                            photo.setOriginalTakenAt(null);
                        } else {
                            if (dateChanged && !Boolean.TRUE.equals(photo.getIsDateEdited())) {
                                photo.setOriginalTakenAt(oldTakenAt);
                            }
                            if (dateChanged || Boolean.TRUE.equals(dto.getIsDateEdited())) {
                                photo.setIsDateEdited(true);
                            }
                        }
                        photo.setTakenAt(newTakenAt);
                    } else if (Boolean.FALSE.equals(dto.getIsDateEdited())) {
                        photo.setIsDateEdited(false);
                        photo.setOriginalTakenAt(null);
                    }

                    if (Boolean.TRUE.equals(dto.getIsDateEdited())
                            && photo.getOriginalTakenAt() == null
                            && dto.getOriginalTakenAt() != null) {
                        photo.setOriginalTakenAt(parseDateTime(dto.getOriginalTakenAt()));
                    }

                    // Track affected clusters on create, move, unlink, or visibility change
                    Long newClusterId = photo.getClusterId();
                    if (!Objects.equals(previousClusterId, newClusterId)) {
                        if (previousClusterId != null) affectedClusterIds.add(previousClusterId);
                        if (newClusterId != null) affectedClusterIds.add(newClusterId);
                    } else if (newClusterId != null && (isNewPhoto || previousVisibility != photo.getVisibility())) {
                        affectedClusterIds.add(newClusterId);
                    }
                }

                Photo savedPhoto = photoRepository.save(photo);

                if (savedPhoto != null && savedPhoto.getPhotoId() != null && localId != null) {
                    localPhotoIdToGlobalId.put(localId, savedPhoto.getPhotoId());
                    if (generatedNewId) {
                        photoIdMappings.add(SyncIdMappingDto.builder()
                                .localId(localId)
                                .globalId(savedPhoto.getPhotoId())
                                .revision(savedPhoto.getRevision())
                                .build());
                    }
                }
            }
        }

        // 3. Resolve cluster thumbnailPhotoLocalId now that photos in the same push have global IDs
        for (Map.Entry<Long, String> entry : pendingClusterThumbLocalIds.entrySet()) {
            Long globalClusterId = entry.getKey();
            String thumbLocalId = entry.getValue();
            Long thumbGlobalId = localPhotoIdToGlobalId.get(thumbLocalId);
            if (thumbGlobalId == null && deviceId != null) {
                thumbGlobalId = photoRepository
                        .findByUserIdAndCreatedDeviceIdAndClientLocalId(user.getId(), deviceId, thumbLocalId)
                        .filter(p -> p.getDeletedAt() == null)
                        .map(Photo::getPhotoId)
                        .orElse(null);
            }
            if (thumbGlobalId == null) {
                continue;
            }
            Cluster cluster = clusterRepository.findById(globalClusterId).orElse(null);
            Photo thumb = photoRepository.findById(thumbGlobalId).orElse(null);
            if (cluster != null && cluster.getDeletedAt() == null
                    && thumb != null && thumb.getDeletedAt() == null
                    && user.getId().equals(thumb.getUserId())
                    && Objects.equals(cluster.getClusterId(), thumb.getClusterId())) {
                cluster.setThumbnailPhotoId(thumb.getPhotoId());
                cluster.setLastModifiedDeviceId(null);
                cluster.setUpdatedAt(now);
                clusterRepository.save(cluster);
            }
        }

        // 4. Authoritative recalculation & empty-cluster auto-soft-delete
        clusterIntegrityHelper.recalculateClusters(affectedClusterIds, user.getId(), now);

        return SyncPushResponseDto.builder()
                .status("SUCCESS")
                .message("Mutations pushed successfully")
                .clusterIdMappings(clusterIdMappings)
                .photoIdMappings(photoIdMappings)
                .rejectedClusters(rejectedClusters.isEmpty() ? null : rejectedClusters)
                .rejectedPhotos(rejectedPhotos.isEmpty() ? null : rejectedPhotos)
                .build();
    }

    private boolean isStaleRevision(Long incomingRevision, Long currentRevision) {
        return incomingRevision != null && currentRevision != null && incomingRevision < currentRevision;
    }

    private String normalizeId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DeltaSyncPullResponseDto pullDeltas(String userEmail, String requestingDeviceId, Long cursor, int limit) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userEmail));

        String trimmedDeviceId = normalizeId(requestingDeviceId);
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
            boolean isEcho = trimmedDeviceId != null && trimmedDeviceId.equals(c.getLastModifiedDeviceId());
            boolean isDeleted = c.getDeletedAt() != null;

            if (isEcho || isDeleted) {
                return ClusterDeltaDto.builder()
                        .clusterId(c.getClusterId())
                        .revision(c.getRevision())
                        .isEcho(isEcho)
                        .isDeleted(isDeleted)
                        .build();
            }

            return ClusterDeltaDto.builder()
                    .clusterId(c.getClusterId())
                    .revision(c.getRevision())
                    .isEcho(false)
                    .isDeleted(false)
                    .location(c.getLocation())
                    .thumbnailPhotoId(c.getThumbnailPhotoId())
                    .thumbnailCleared(c.getThumbnailPhotoId() == null ? Boolean.TRUE : null)
                    .photoCount(c.getPhotoCount())
                    .visibility(c.getVisibility())
                    .publicPhotoCount(c.getPublicPhotoCount())
                    .privatePhotoCount(c.getPrivatePhotoCount())
                    .build();
        }).toList();

        List<PhotoDeltaDto> photoDtos = photos.stream().map(p -> {
            boolean isEcho = trimmedDeviceId != null && trimmedDeviceId.equals(p.getLastModifiedDeviceId());
            boolean isDeleted = p.getDeletedAt() != null;

            if (isEcho || isDeleted) {
                return PhotoDeltaDto.builder()
                        .photoId(p.getPhotoId())
                        .revision(p.getRevision())
                        .isEcho(isEcho)
                        .isDeleted(isDeleted)
                        .build();
            }

            boolean origLocMissing = p.getOriginalLatitude() == null
                    && p.getOriginalLongitude() == null
                    && p.getOriginalLocationName() == null;

            return PhotoDeltaDto.builder()
                    .photoId(p.getPhotoId())
                    .revision(p.getRevision())
                    .isEcho(false)
                    .isDeleted(false)
                    .clusterId(p.getClusterId())
                    .clusterCleared(p.getClusterId() == null ? Boolean.TRUE : null)
                    .name(p.getName())
                    .photoUrl(p.getPhotoUrl())
                    .previewUrl(p.getPreviewUrl())
                    .thumbnailUrl(p.getThumbnailUrl())
                    .takenAt(formatUtcIso(p.getTakenAt()))
                    .editedAt(formatUtcIso(p.getEditedAt()))
                    .location(p.getLocation())
                    .locationCleared(p.getLocation() == null ? Boolean.TRUE : null)
                    .isLocationEdited(Boolean.TRUE.equals(p.getIsLocationEdited()))
                    .isDateEdited(Boolean.TRUE.equals(p.getIsDateEdited()))
                    .originalLatitude(p.getOriginalLatitude())
                    .originalLongitude(p.getOriginalLongitude())
                    .originalLocationName(p.getOriginalLocationName())
                    .originalLocationCleared(origLocMissing ? Boolean.TRUE : null)
                    .originalTakenAt(formatUtcIso(p.getOriginalTakenAt()))
                    .originalTakenAtCleared(p.getOriginalTakenAt() == null ? Boolean.TRUE : null)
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

    private String formatUtcIso(LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }
        return dateTime.atOffset(ZoneOffset.UTC).format(UTC_ISO_FORMATTER);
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
        return Duration.between(a, b).abs().compareTo(Duration.ofSeconds(1)) >= 0;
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
