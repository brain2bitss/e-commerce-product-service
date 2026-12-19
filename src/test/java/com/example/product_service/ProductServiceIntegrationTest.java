package com.example.product_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.product_service.domain.OutboxEvent;
import com.example.product_service.repository.OutboxEventRepository;
import com.example.product_service.service.OutboxEventService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "app.outbox.relay-enabled=false")
class ProductServiceIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("product_db")
            .withUsername("test")
            .withPassword("test");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private OutboxEventService outboxEventService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Test
    void flywayV1ToV3ApplyAndOutboxEventPersists() {
        outboxEventService.enqueue("PRODUCT", "101", "PRODUCT_CREATED", Map.of("id", 101));

        List<OutboxEvent> pending = outboxEventRepository.findAll();
        assertThat(pending).isNotEmpty();

        OutboxEvent last = pending.get(pending.size() - 1);
        assertThat(last.getAggregateId()).isEqualTo("101");
        assertThat(last.getEventType()).isEqualTo("PRODUCT_CREATED");
        assertThat(last.getStatus()).isEqualTo("PENDING");
    }
}
