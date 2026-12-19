package com.example.product_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.product_service.domain.IdempotencyKey;
import com.example.product_service.exception.DuplicateResourceException;
import com.example.product_service.repository.IdempotencyKeyRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private IdempotencyKeyRepository repository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private JsonMapper jsonMapper;
    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        jsonMapper = JsonMapper.builder().build();
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        service = new IdempotencyService(repository, jsonMapper, txTemplate, txTemplate);
    }

    @Test
    void executesDirectlyWhenKeyIsMissing() {
        AtomicInteger calls = new AtomicInteger(0);

        IdempotencyService.ReplayResult<String> result = service.execute(
                null,
                "POST",
                "/api/v1/products",
                Map.of("name", "Phone"),
                String.class,
                201,
                () -> {
                    calls.incrementAndGet();
                    return "created";
                }
        );

        assertThat(result.statusCode()).isEqualTo(201);
        assertThat(result.body()).isEqualTo("created");
        assertThat(result.replayed()).isFalse();
        assertThat(calls.get()).isEqualTo(1);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void replaysCompletedResponseWithoutReExecutingAction() throws Exception {
        Map<String, String> payload = Map.of("name", "Phone");
        String hash = sha256(jsonMapper.writeValueAsString(payload));

        IdempotencyKey existing = new IdempotencyKey();
        existing.setIdempotencyKey("idem-1");
        existing.setMethod("POST");
        existing.setPath("/api/v1/products");
        existing.setRequestHash(hash);
        existing.setStatus("COMPLETED");
        existing.setStatusCode(201);
        existing.setResponseBody("\"saved-body\"");

        when(repository.findByIdempotencyKeyAndMethodAndPath("idem-1", "POST", "/api/v1/products"))
                .thenReturn(Optional.of(existing));

        AtomicInteger calls = new AtomicInteger(0);
        IdempotencyService.ReplayResult<String> result = service.execute(
                "idem-1",
                "POST",
                "/api/v1/products",
                payload,
                String.class,
                201,
                () -> {
                    calls.incrementAndGet();
                    return "should-not-run";
                }
        );

        assertThat(result.replayed()).isTrue();
        assertThat(result.statusCode()).isEqualTo(201);
        assertThat(result.body()).isEqualTo("saved-body");
        assertThat(calls.get()).isZero();
    }

    @Test
    void throwsConflictWhenKeyReusedWithDifferentPayload() {
        IdempotencyKey existing = new IdempotencyKey();
        existing.setIdempotencyKey("idem-2");
        existing.setMethod("POST");
        existing.setPath("/api/v1/products");
        existing.setRequestHash("different-hash");
        existing.setStatus("COMPLETED");

        when(repository.findByIdempotencyKeyAndMethodAndPath("idem-2", "POST", "/api/v1/products"))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.execute(
                "idem-2",
                "POST",
                "/api/v1/products",
                Map.of("name", "Tablet"),
                String.class,
                201,
                () -> "ignored"
        )).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void deletesInProgressRecordWhenActionFails() {
        when(repository.findByIdempotencyKeyAndMethodAndPath("idem-3", "POST", "/api/v1/products"))
                .thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyKey.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThatThrownBy(() -> service.execute(
                "idem-3",
                "POST",
                "/api/v1/products",
                Map.of("name", "Laptop"),
                String.class,
                201,
                () -> {
                    throw new IllegalStateException("DB error");
                }
        )).isInstanceOf(IllegalStateException.class);

        verify(repository).deleteByKey(eq("idem-3"), eq("POST"), eq("/api/v1/products"));
    }

    private String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(bytes);
    }
}
