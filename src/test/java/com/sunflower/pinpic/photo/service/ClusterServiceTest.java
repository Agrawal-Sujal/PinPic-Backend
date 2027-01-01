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
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClusterServiceTest {

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private PhotoRepository photoRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ClusterIntegrityHelper clusterIntegrityHelper;

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query lockQuery;

    @InjectMocks
    private ClusterService clusterService;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = User.builder()
                .id(42L)
                .email("owner@example.com")
                .build();
        lenient().when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        lenient().when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        lenient().when(lockQuery.getSingleResult()).thenReturn(null);
    }

    @Test
    void getUserClusters_usesNonDeletedQueryAndFiltersEmpty() {
        Cluster active = Cluster.builder().clusterId(1L).userId(owner.getId()).photoCount(3).build();
        Cluster empty = Cluster.builder().clusterId(2L).userId(owner.getId()).photoCount(0).build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findByUserIdAndDeletedAtIsNull(owner.getId())).thenReturn(List.of(active, empty));

        List<ClusterDto> result = clusterService.getUserClusters(owner.getEmail());

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getClusterId());
    }

    @Test
    void deleteCluster_empty_softDeletesAfterAcquiringAdvisoryLockBeforeRead() {
        Cluster cluster = Cluster.builder().clusterId(10L).userId(owner.getId()).photoCount(0).build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(10L)).thenReturn(Optional.of(cluster));
        when(clusterIntegrityHelper.hasActivePhotos(10L, owner.getId())).thenReturn(false);

        clusterService.deleteCluster(10L, owner.getEmail());

        ArgumentCaptor<Cluster> captor = ArgumentCaptor.forClass(Cluster.class);
        InOrder inOrder = inOrder(lockQuery, clusterRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(clusterRepository).findById(10L);
        inOrder.verify(clusterRepository).save(captor.capture());

        assertNotNull(captor.getValue().getDeletedAt());
        assertNull(captor.getValue().getLastModifiedDeviceId());
    }

    @Test
    void deleteCluster_withActivePhotos_throwsConflict() {
        Cluster cluster = Cluster.builder().clusterId(10L).userId(owner.getId()).photoCount(1).build();
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(10L)).thenReturn(Optional.of(cluster));
        when(clusterIntegrityHelper.hasActivePhotos(10L, owner.getId())).thenReturn(true);

        assertThrows(ConflictException.class, () -> clusterService.deleteCluster(10L, owner.getEmail()));
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void deleteCluster_alreadyDeleted_isNoOp() {
        LocalDateTime deletedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        Cluster cluster = Cluster.builder().clusterId(11L).userId(owner.getId()).deletedAt(deletedAt).build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(11L)).thenReturn(Optional.of(cluster));

        clusterService.deleteCluster(11L, owner.getEmail());

        assertEquals(deletedAt, cluster.getDeletedAt());
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void deleteCluster_unauthorizedUser_throws() {
        Cluster otherUsersCluster = Cluster.builder().clusterId(12L).userId(99L).build();
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(12L)).thenReturn(Optional.of(otherUsersCluster));

        assertThrows(AccessDeniedException.class,
                () -> clusterService.deleteCluster(12L, owner.getEmail()));
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void deleteCluster_notFound_throws() {
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> clusterService.deleteCluster(999L, owner.getEmail()));
    }

    @Test
    void saveOrUpdateCluster_update_acquiresLockBeforeReadAndRejectsDeleted() {
        Cluster deleted = Cluster.builder().clusterId(20L).userId(owner.getId()).deletedAt(LocalDateTime.now()).build();
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(20L)).thenReturn(Optional.of(deleted));

        assertThrows(ConflictException.class, () ->
                clusterService.saveOrUpdateCluster(ClusterDto.builder().clusterId(20L).build(), owner.getEmail()));

        InOrder inOrder = inOrder(lockQuery, clusterRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(clusterRepository).findById(20L);
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void saveOrUpdateCluster_rejectsOtherUsersThumbnailPhoto() {
        Photo otherPhoto = Photo.builder().photoId(50L).userId(99L).build();
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findById(50L)).thenReturn(Optional.of(otherPhoto));

        assertThrows(AccessDeniedException.class,
                () -> clusterService.saveOrUpdateCluster(ClusterDto.builder().thumbnailPhotoId(50L).build(), owner.getEmail()));
        verify(clusterRepository, never()).save(any());
    }
}
