package com.example.product_service.service;

import com.example.product_service.domain.IdempotencyKey;
import com.example.product_service.exception.DuplicateResourceException;
import com.example.product_service.repository.IdempotencyKeyRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    public record ReplayResult<T>(int statusCode, T body, boolean replayed) {}

    private final IdempotencyKeyRepository repository;

    @Qualifier("cacheObjectMapper")
    private final JsonMapper cacheObjectMapper;

    @Qualifier("requiresNewTx")
    private final TransactionTemplate requiresNewTx;

    @Qualifier("requiredTx")
    private final TransactionTemplate requiredTx;

    public <T> ReplayResult<T> execute(
            String idempotencyKey,
            String method,
            String path,
            Object requestPayload,
            Class<T> responseType,
            int successStatus,
            Supplier<T> action
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return new ReplayResult<>(successStatus, action.get(), false);
        }

        String normalizedKey = idempotencyKey.trim();
        String hash = sha256(writeJson(requestPayload));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        Optional<IdempotencyKey> existingOpt = requiresNewTx.execute(
                s -> repository.findByIdempotencyKeyAndMethodAndPath(normalizedKey, method, path)
        );

        if (existingOpt != null && existingOpt.isPresent()) {
            IdempotencyKey existing = existingOpt.get();
            if (!existing.getRequestHash().equals(hash)) {
                throw new DuplicateResourceException("Idempotency-Key reused with a different request payload");
            }
            if ("COMPLETED".equals(existing.getStatus()) && existing.getResponseBody() != null) {
                T cachedBody = readJson(existing.getResponseBody(), responseType);
                return new ReplayResult<>(existing.getStatusCode(), cachedBody, true);
            }
            throw new DuplicateResourceException("Request with this Idempotency-Key is already in progress");
        }

        try {
            requiresNewTx.executeWithoutResult(s -> {
                IdempotencyKey record = new IdempotencyKey();
                record.setIdempotencyKey(normalizedKey);
                record.setMethod(method);
                record.setPath(path);
                record.setRequestHash(hash);
                record.setStatus("IN_PROGRESS");
                record.setCreatedAt(now);
                record.setExpiresAt(now.plusHours(24));
                repository.saveAndFlush(record);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Duplicate Idempotency-Key conflict");
        }

        T result;
        try {
            result = requiredTx.execute(s -> action.get());
        } catch (RuntimeException ex) {
            requiresNewTx.executeWithoutResult(
                    s -> repository.deleteByKey(normalizedKey, method, path)
            );
            throw ex;
        }

        String body = writeJson(result);
        requiresNewTx.executeWithoutResult(
                s -> repository.markCompleted(normalizedKey, method, path, successStatus, body)
        );

        return new ReplayResult<>(successStatus, result, false);
    }

    private String writeJson(Object payload) {
        try {
            return cacheObjectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize idempotency payload", ex);
        }
    }

    private <T> T readJson(String json, Class<T> responseType) {
        try {
            return cacheObjectMapper.readValue(json, responseType);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize idempotency response", ex);
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute request hash", ex);
        }
    }
}
