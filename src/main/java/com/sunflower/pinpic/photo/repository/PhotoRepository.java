package com.sunflower.pinpic.photo.repository;

import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.entity.Visibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface PhotoRepository extends JpaRepository<Photo, Long> {
    List<Photo> findByUserId(Long userId);
    List<Photo> findByClusterId(Long clusterId);

    @Query("SELECT p FROM Photo p WHERE p.userId = :userId AND p.deletedAt IS NULL AND p.visibility IN :visibilities")
    List<Photo> findVisiblePhotosForUser(
        @Param("userId") Long userId,
        @Param("visibilities") Collection<Visibility> visibilities
    );

    List<Photo> findByUserIdAndRevisionGreaterThanOrderByRevisionAsc(
        Long userId,
        Long revision,
        org.springframework.data.domain.Pageable pageable
    );
}
