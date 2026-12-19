# E-Commerce Product Service

Production-grade Product Catalog Service built with **Spring Boot 4**, **PostgreSQL**, **Flyway**, **Redis**, **Spring Security**, and **Micrometer/Prometheus**.

## Key Features
- **Data & Schema:** Product / Variant (SKU) model with JSONB attributes, `BigDecimal` pricing, DB constraints, Flyway migrations (`V1`–`V3`), keyset pagination, `@Version` optimistic locking, and soft deletes.
- **Redis Caching:** Cache-aside reads with explicit write invalidation, per-key stampede lock, negative caching for missing keys, and graceful fallback to PostgreSQL when Redis is unavailable.
- **API Reliability & Security:** Versioned `/api/v1/products` endpoints, ProblemDetail error handling, OpenAPI/Swagger UI, PostgreSQL-backed `Idempotency-Key` support (`POST`/`PUT`), graceful shutdown, Basic Auth RBAC (`CATALOG_MANAGER` / `ADMIN`), and Jsoup HTML sanitization.
- **Events & Observability:** Transactional Outbox (`outbox_events`) with scheduled per-event relay, `X-Correlation-Id` MDC propagation, Actuator health probes, and Prometheus metrics (`/actuator/prometheus`).

## Quick Start

1. Copy environment variables:
   ```cmd
   copy .env.example .env
   ```
2. Start PostgreSQL and Redis (add `--profile observability` to also run Prometheus on port `9090`):
   ```cmd
   docker compose up -d
   ```
3. Run the service:
   ```cmd
   mvnw.cmd spring-boot:run
   ```

## Caching Trade-Offs
- **Cache-aside + explicit invalidation** keeps reads fast while preventing stale reads after writes, at the cost of a small race window during concurrent read/write operations.
- **Per-key locks** prevent thundering-herd DB spikes on cold/expired hot keys, trading minor tail latency for competing readers.
- **Negative caching** stops cache-penetration scans for nonexistent IDs/slugs using short TTLs to limit stale misses if a product is later created.
- **Graceful fallback** serves traffic directly from PostgreSQL when Redis is unreachable, prioritizing availability over latency.

## Running Tests
```cmd
mvnw.cmd test
```
Integration tests use Testcontainers and automatically skip if Docker is not available.

## Useful Endpoints
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health: `http://localhost:8080/actuator/health`
- Prometheus metrics: `http://localhost:8080/actuator/prometheus`
