package com.example.product_service.repository;

import com.example.product_service.domain.OutboxEvent;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    @Query("""
            SELECT e FROM OutboxEvent e
            WHERE e.status = 'PENDING' AND e.retryCount < :maxRetries
            ORDER BY e.createdAt ASC, e.id ASC
            """)
    List<OutboxEvent> findPendingBatch(@Param("maxRetries") int maxRetries, Pageable pageable);
}
