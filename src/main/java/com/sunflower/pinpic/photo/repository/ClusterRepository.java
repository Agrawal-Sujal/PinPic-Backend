package com.sunflower.pinpic.photo.repository;

import com.sunflower.pinpic.photo.entity.Cluster;
import com.sunflower.pinpic.photo.entity.Visibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ClusterRepository extends JpaRepository<Cluster, Long> {
    List<Cluster> findByUserId(Long userId);

    List<Cluster> findByUserIdAndDeletedAtIsNull(Long userId);

    Optional<Cluster> findByUserIdAndCreatedDeviceIdAndClientLocalId(
            Long userId,
            String createdDeviceId,
            String clientLocalId
    );

    @Query("SELECT c FROM Cluster c WHERE c.userId = :userId AND c.deletedAt IS NULL AND c.visibility IN :visibilities AND c.photoCount > 0 AND c.location.latitude IS NOT NULL AND c.location.longitude IS NOT NULL")
    List<Cluster> findVisibleClustersForUser(
            @Param("userId") Long userId,
            @Param("visibilities") Collection<Visibility> visibilities
    );
}
