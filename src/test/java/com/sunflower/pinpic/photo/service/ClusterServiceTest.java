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
import static org.mockito.ArgumentMatchers.anyString;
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
    }

    @Test
    void getUserClusters_usesNonDeletedQuery() {
        Cluster active = Cluster.builder()
                .clusterId(1L)
                .userId(owner.getId())
                .photoCount(3)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findByUserIdAndDeletedAtIsNull(owner.getId())).thenReturn(List.of(active));

        List<ClusterDto> result = clusterService.getUserClusters(owner.getEmail());

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getClusterId());
        verify(clusterRepository).findByUserIdAndDeletedAtIsNull(owner.getId());
        verify(clusterRepository, never()).findByUserId(any());
    }

    @Test
    void deleteCluster_softDeletesAfterAcquiringAdvisoryLock() {
        Cluster cluster = Cluster.builder()
                .clusterId(10L)
                .userId(owner.getId())
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(10L)).thenReturn(Optional.of(cluster));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);

        clusterService.deleteCluster(10L, owner.getEmail());

        ArgumentCaptor<Cluster> captor = ArgumentCaptor.forClass(Cluster.class);
        InOrder inOrder = inOrder(lockQuery, clusterRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(clusterRepository).save(captor.capture());

        Cluster saved = captor.getValue();
        assertNotNull(saved.getDeletedAt());
        assertNotNull(saved.getUpdatedAt());
        verify(clusterRepository, never()).delete(any());
    }

    @Test
    void deleteCluster_alreadyDeleted_isNoOp() {
        LocalDateTime deletedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        Cluster cluster = Cluster.builder()
                .clusterId(11L)
                .userId(owner.getId())
                .deletedAt(deletedAt)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(11L)).thenReturn(Optional.of(cluster));

        clusterService.deleteCluster(11L, owner.getEmail());

        assertEquals(deletedAt, cluster.getDeletedAt());
        verifyNoInteractions(entityManager);
        verify(clusterRepository, never()).save(any());
        verify(clusterRepository, never()).delete(any());
    }

    @Test
    void deleteCluster_unauthorizedUser_throwsWithoutLockOrModification() {
        Cluster otherUsersCluster = Cluster.builder()
                .clusterId(12L)
                .userId(99L)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(12L)).thenReturn(Optional.of(otherUsersCluster));

        assertThrows(AccessDeniedException.class,
                () -> clusterService.deleteCluster(12L, owner.getEmail()));

        assertNull(otherUsersCluster.getDeletedAt());
        verify(entityManager, never()).createNativeQuery(anyString());
        verify(clusterRepository, never()).save(any());
        verify(clusterRepository, never()).delete(any());
    }

    @Test
    void deleteCluster_notFound_throws() {
        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> clusterService.deleteCluster(999L, owner.getEmail()));

        verifyNoInteractions(entityManager);
        verify(clusterRepository, never()).save(any());
        verify(clusterRepository, never()).delete(any());
    }

    @Test
    void saveOrUpdateCluster_create_acquiresAdvisoryLockBeforeSave() {
        ClusterDto dto = ClusterDto.builder()
                .photoCount(2)
                .publicPhotoCount(2)
                .privatePhotoCount(0)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);
        when(clusterRepository.save(any(Cluster.class))).thenAnswer(inv -> {
            Cluster c = inv.getArgument(0);
            c.setClusterId(100L);
            return c;
        });

        ClusterDto result = clusterService.saveOrUpdateCluster(dto, owner.getEmail());

        assertEquals(100L, result.getClusterId());
        InOrder inOrder = inOrder(lockQuery, clusterRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(clusterRepository).save(any(Cluster.class));
    }

    @Test
    void saveOrUpdateCluster_update_acquiresAdvisoryLockBeforeSave() {
        Cluster existing = Cluster.builder()
                .clusterId(20L)
                .userId(owner.getId())
                .photoCount(1)
                .build();
        ClusterDto dto = ClusterDto.builder()
                .clusterId(20L)
                .photoCount(5)
                .publicPhotoCount(3)
                .privatePhotoCount(2)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(20L)).thenReturn(Optional.of(existing));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);
        when(clusterRepository.save(any(Cluster.class))).thenAnswer(inv -> inv.getArgument(0));

        ClusterDto result = clusterService.saveOrUpdateCluster(dto, owner.getEmail());

        assertEquals(5, result.getPhotoCount());
        InOrder inOrder = inOrder(lockQuery, clusterRepository);
        inOrder.verify(lockQuery).getSingleResult();
        inOrder.verify(clusterRepository).save(existing);
    }

    @Test
    void saveOrUpdateCluster_unauthorizedUpdate_throwsWithoutLock() {
        Cluster other = Cluster.builder()
                .clusterId(21L)
                .userId(99L)
                .build();
        ClusterDto dto = ClusterDto.builder()
                .clusterId(21L)
                .photoCount(5)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(clusterRepository.findById(21L)).thenReturn(Optional.of(other));

        assertThrows(AccessDeniedException.class,
                () -> clusterService.saveOrUpdateCluster(dto, owner.getEmail()));

        verifyNoInteractions(entityManager);
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void saveOrUpdateCluster_rejectsOtherUsersThumbnailPhoto() {
        Photo otherPhoto = Photo.builder().photoId(50L).userId(99L).build();
        ClusterDto dto = ClusterDto.builder()
                .thumbnailPhotoId(50L)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findById(50L)).thenReturn(Optional.of(otherPhoto));

        assertThrows(AccessDeniedException.class,
                () -> clusterService.saveOrUpdateCluster(dto, owner.getEmail()));

        verifyNoInteractions(entityManager);
        verify(clusterRepository, never()).save(any());
    }

    @Test
    void saveOrUpdateCluster_allowsOwnThumbnailPhoto() {
        Photo ownPhoto = Photo.builder().photoId(51L).userId(owner.getId()).build();
        ClusterDto dto = ClusterDto.builder()
                .thumbnailPhotoId(51L)
                .build();

        when(userRepository.findByEmail(owner.getEmail())).thenReturn(Optional.of(owner));
        when(photoRepository.findById(51L)).thenReturn(Optional.of(ownPhoto));
        when(entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext(:lockKey))"))
                .thenReturn(lockQuery);
        when(lockQuery.setParameter("lockKey", "42")).thenReturn(lockQuery);
        when(lockQuery.getSingleResult()).thenReturn(null);
        when(clusterRepository.save(any(Cluster.class))).thenAnswer(inv -> inv.getArgument(0));

        ClusterDto result = clusterService.saveOrUpdateCluster(dto, owner.getEmail());

        assertEquals(51L, result.getThumbnailPhotoId());
        verify(clusterRepository).save(any(Cluster.class));
    }
}
