package com.example.product_service.service;

import com.example.product_service.domain.OutboxEvent;
import com.example.product_service.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.outbox", name = "relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private final OutboxEventRepository repository;
    private final TransactionTemplate requiredTx;
    private final int batchSize;
    private final int maxRetries;
    private final Counter publishedCounter;
    private final Counter failedCounter;

    public OutboxRelayScheduler(
            OutboxEventRepository repository,
            @Qualifier("requiredTx") TransactionTemplate requiredTx,
            @Value("${app.outbox.batch-size:50}") int batchSize,
            @Value("${app.outbox.max-retries:5}") int maxRetries,
            MeterRegistry meterRegistry
    ) {
        this.repository = repository;
        this.requiredTx = requiredTx;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
        this.publishedCounter = meterRegistry.counter("product_outbox_events_published");
        this.failedCounter = meterRegistry.counter("product_outbox_events_failed");
    }

    @Scheduled(fixedDelayString = "${app.outbox.relay-delay-ms:5000}")
    public void relayPendingEvents() {
        List<OutboxEvent> batch = repository.findPendingBatch(maxRetries, PageRequest.of(0, batchSize));
        for (OutboxEvent event : batch) {
            try {
                requiredTx.executeWithoutResult(status -> {
                    log.info(
                            "Publishing outbox event id={} type={} aggregate={}:{}",
                            event.getId(),
                            event.getEventType(),
                            event.getAggregateType(),
                            event.getAggregateId()
                    );
                    event.setStatus("PUBLISHED");
                    event.setProcessedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    event.setLastError(null);
                    repository.save(event);
                });
                publishedCounter.increment();
            } catch (Exception ex) {
                int nextRetry = event.getRetryCount() + 1;
                requiredTx.executeWithoutResult(status -> {
                    event.setRetryCount(nextRetry);
                    event.setLastError(ex.getMessage());
                    if (nextRetry >= maxRetries) {
                        event.setStatus("DEAD_LETTER");
                    }
                    repository.save(event);
                });
                failedCounter.increment();
                log.warn("Outbox event id={} relay failed (attempt {}): {}", event.getId(), nextRetry, ex.getMessage());
            }
        }
    }
}
