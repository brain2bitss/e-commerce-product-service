package com.example.product_service.service;

import com.example.product_service.domain.OutboxEvent;
import com.example.product_service.repository.OutboxEventRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class OutboxEventService {

    private final OutboxEventRepository repository;

    @Qualifier("cacheObjectMapper")
    private final JsonMapper cacheObjectMapper;

    @Transactional
    public void enqueue(String aggregateType, String aggregateId, String eventType, Object payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayloadJson(writeJson(payload));
        event.setStatus("PENDING");
        event.setRetryCount(0);
        event.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        repository.save(event);
    }

    private String writeJson(Object payload) {
        try {
            return cacheObjectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }
}
