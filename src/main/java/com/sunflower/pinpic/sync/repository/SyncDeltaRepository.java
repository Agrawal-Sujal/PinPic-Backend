package com.sunflower.pinpic.sync.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class SyncDeltaRepository {

    public static final String ENTITY_CLUSTER = "CLUSTER";
    public static final String ENTITY_PHOTO = "PHOTO";

    private static final String PULL_DELTAS_SQL = """
            (SELECT 'CLUSTER' AS entity_type, cluster_id AS entity_id, revision
             FROM clusters
             WHERE user_id = :userId AND revision > :sinceCursor
             ORDER BY revision ASC
             LIMIT :fetchLimit)
            UNION ALL
            (SELECT 'PHOTO' AS entity_type, photo_id AS entity_id, revision
             FROM photos
             WHERE user_id = :userId AND revision > :sinceCursor
             ORDER BY revision ASC
             LIMIT :fetchLimit)
            ORDER BY revision ASC
            LIMIT :fetchLimit
            """;

    private final EntityManager entityManager;

    public List<SyncDeltaEntry> findDeltasAfterRevision(Long userId, long sinceCursor, int fetchLimit) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(PULL_DELTAS_SQL)
                .setParameter("userId", userId)
                .setParameter("sinceCursor", sinceCursor)
                .setParameter("fetchLimit", fetchLimit)
                .getResultList();

        return rows.stream()
                .map(row -> new SyncDeltaEntry(
                        String.valueOf(row[0]),
                        ((Number) row[1]).longValue(),
                        ((Number) row[2]).longValue()
                ))
                .toList();
    }

    public record SyncDeltaEntry(String entityType, Long entityId, Long revision) {
    }
}
