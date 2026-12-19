package com.example.product_service.repository;

import com.example.product_service.domain.IdempotencyKey;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByIdempotencyKeyAndMethodAndPath(
            String idempotencyKey,
            String method,
            String path
    );

    @Modifying
    @Query("""
            UPDATE IdempotencyKey k
            SET k.status = 'COMPLETED', k.statusCode = :statusCode, k.responseBody = :responseBody
            WHERE k.idempotencyKey = :key AND k.method = :method AND k.path = :path
            """)
    void markCompleted(
            @Param("key") String key,
            @Param("method") String method,
            @Param("path") String path,
            @Param("statusCode") int statusCode,
            @Param("responseBody") String responseBody
    );

    @Modifying
    @Query("""
            DELETE FROM IdempotencyKey k
            WHERE k.idempotencyKey = :key AND k.method = :method AND k.path = :path
            """)
    void deleteByKey(
            @Param("key") String key,
            @Param("method") String method,
            @Param("path") String path
    );
}
