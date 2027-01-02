package com.sunflower.pinpic.user.repository;

import com.sunflower.pinpic.user.entity.AuthToken;
import com.sunflower.pinpic.user.entity.AuthTokenType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {

    Optional<AuthToken> findTopByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
            Long userId,
            AuthTokenType tokenType
    );

    Optional<AuthToken> findTopByUserIdAndTokenTypeOrderByCreatedAtDesc(
            Long userId,
            AuthTokenType tokenType
    );

    @Modifying
    @Query("UPDATE AuthToken t SET t.usedAt = :usedAt WHERE t.user.id = :userId AND t.tokenType = :tokenType AND t.usedAt IS NULL")
    int invalidateActiveTokens(
            @Param("userId") Long userId,
            @Param("tokenType") AuthTokenType tokenType,
            @Param("usedAt") LocalDateTime usedAt
    );
}
