package com.sunflower.pinpic.photo.repository;

import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface PhotoRepository extends JpaRepository<Photo, Long> {
    List<Photo> findByUserId(Long userId);
    List<Photo> findByClusterId(Long clusterId);

    @Query("SELECT p FROM Photo p WHERE p.clusterId = :clusterId AND p.userId = :userId AND p.deletedAt IS NULL ORDER BY COALESCE(p.takenAt, p.uploadedAt) DESC, p.photoId DESC")
    List<Photo> findActiveByClusterIdAndUserIdOrdered(
        @Param("clusterId") Long clusterId,
        @Param("userId") Long userId
    );

    Optional<Photo> findByUserIdAndCreatedDeviceIdAndClientLocalId(
        Long userId,
        String createdDeviceId,
        String clientLocalId
    );

    @Query("SELECT p FROM Photo p WHERE p.userId = :userId AND p.deletedAt IS NULL AND p.visibility IN :visibilities")
    List<Photo> findVisiblePhotosForUser(
        @Param("userId") Long userId,
        @Param("visibilities") Collection<Visibility> visibilities
    );

    @Query(
        value = "SELECT p FROM Photo p WHERE p.userId = :userId AND p.deletedAt IS NULL AND p.visibility IN :visibilities ORDER BY COALESCE(p.takenAt, p.uploadedAt) DESC, p.photoId DESC",
        countQuery = "SELECT COUNT(p) FROM Photo p WHERE p.userId = :userId AND p.deletedAt IS NULL AND p.visibility IN :visibilities"
    )
    Page<Photo> findVisiblePhotosForUserPaged(
        @Param("userId") Long userId,
        @Param("visibilities") Collection<Visibility> visibilities,
        Pageable pageable
    );
}
