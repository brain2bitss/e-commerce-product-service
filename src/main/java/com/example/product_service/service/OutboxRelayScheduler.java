package com.example.product_service.service;

import com.example.product_service.domain.OutboxEvent;
import com.example.product_service.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.outbox", name = "relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final OutboxEventRepository repository;
    private final TransactionTemplate requiredTx;
    private final ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;
    private final boolean kafkaEnabled;
    private final String catalogProductsTopic;
    private final int batchSize;
    private final int maxRetries;
    private final Counter publishedCounter;
    private final Counter failedCounter;

    public OutboxRelayScheduler(
            OutboxEventRepository repository,
            @Qualifier("requiredTx") TransactionTemplate requiredTx,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            @Value("${app.kafka.enabled:false}") boolean kafkaEnabled,
            @Value("${app.kafka.topics.catalog-products:catalog.products.v1}") String catalogProductsTopic,
            @Value("${app.outbox.batch-size:50}") int batchSize,
            @Value("${app.outbox.max-retries:5}") int maxRetries,
            MeterRegistry meterRegistry
    ) {
        this.repository = repository;
        this.requiredTx = requiredTx;
        this.kafkaTemplateProvider = kafkaTemplateProvider;
        this.kafkaEnabled = kafkaEnabled;
        this.catalogProductsTopic = catalogProductsTopic;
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
                if (kafkaEnabled) {
                    publishToKafka(event);
                } else {
                    log.info(
                            "Publishing outbox event (Kafka disabled) id={} type={} aggregate={}:{}",
                            event.getId(),
                            event.getEventType(),
                            event.getAggregateType(),
                            event.getAggregateId()
                    );
                }
                requiredTx.executeWithoutResult(status -> {
                    event.setStatus("PUBLISHED");
                    event.setProcessedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    event.setLastError(null);
                    repository.save(event);
                });
                publishedCounter.increment();
            } catch (Exception ex) {
                int nextRetry = event.getRetryCount() + 1;
                String truncatedError = truncateError(ex.getMessage());
                requiredTx.executeWithoutResult(status -> {
                    event.setRetryCount(nextRetry);
                    event.setLastError(truncatedError);
                    if (nextRetry >= maxRetries) {
                        event.setStatus("DEAD_LETTER");
                    }
                    repository.save(event);
                });
                failedCounter.increment();
                log.warn("Outbox event id={} relay failed (attempt {}): {}", event.getId(), nextRetry, truncatedError);
            }
        }
    }

    private void publishToKafka(OutboxEvent event) throws Exception {
        KafkaTemplate<String, String> kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        if (kafkaTemplate == null) {
            throw new IllegalStateException("KafkaTemplate bean is not available while app.kafka.enabled=true");
        }
        ProducerRecord<String, String> record = new ProducerRecord<>(
                catalogProductsTopic,
                event.getAggregateId(),
                event.getPayloadJson()
        );
        record.headers().add("eventId", String.valueOf(event.getId()).getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
        record.headers().add("aggregateType", event.getAggregateType().getBytes(StandardCharsets.UTF_8));
        String correlationId = MDC.get("correlationId");
        if (correlationId != null && !correlationId.isBlank()) {
            record.headers().add("X-Correlation-Id", correlationId.getBytes(StandardCharsets.UTF_8));
        }
        kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
        log.info(
                "Published outbox event id={} type={} to topic={}",
                event.getId(),
                event.getEventType(),
                catalogProductsTopic
        );
    }

    private String truncateError(String message) {
        if (message == null || message.length() <= MAX_ERROR_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_ERROR_LENGTH);
    }
}
