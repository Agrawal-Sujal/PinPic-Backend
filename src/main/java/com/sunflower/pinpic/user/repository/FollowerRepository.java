package com.sunflower.pinpic.user.repository;

import com.sunflower.pinpic.user.entity.Follower;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FollowerRepository extends JpaRepository<Follower, Long> {
    Optional<Follower> findByFollowerIdAndFollowingId(Long followerId, Long followingId);
    List<Follower> findAllByFollowerId(Long followerId);
    List<Follower> findAllByFollowingId(Long followingId);
    boolean existsByFollowerIdAndFollowingId(Long followerId, Long followingId);
}
