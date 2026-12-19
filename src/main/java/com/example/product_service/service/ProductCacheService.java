package com.example.product_service.service;

import com.example.product_service.config.CacheProperties;
import com.example.product_service.exception.ProductNotFoundException;
import com.example.product_service.web.dto.ProductResponse;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductCacheService {

    private static final String MISS_SENTINEL = "__MISS__";

    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    @Qualifier("cacheObjectMapper")
    private final JsonMapper cacheObjectMapper;
    private final CacheProperties properties;
    private final MeterRegistry meterRegistry;

    public ProductResponse getByIdWithCache(Long id, Supplier<ProductResponse> dbLoader) {
        return getWithCache(
                "id:" + id,
                "product:id:" + id,
                "product:miss:id:" + id,
                dbLoader
        );
    }

    public ProductResponse getBySlugWithCache(String slug, Supplier<ProductResponse> dbLoader) {
        String normalized = slug.trim().toLowerCase();
        return getWithCache(
                "slug:" + normalized,
                "product:slug:" + normalized,
                "product:miss:slug:" + normalized,
                dbLoader
        );
    }

    public void putProduct(ProductResponse response) {
        if (response == null) {
            return;
        }
        try {
            String json = cacheObjectMapper.writeValueAsString(response);
            Duration ttl = jitteredTtl(properties.productTtlSeconds());
            String idKey = "product:id:" + response.id();
            String slugKey = "product:slug:" + response.slug().trim().toLowerCase();

            redisTemplate.opsForValue().set(idKey, json, ttl);
            redisTemplate.opsForValue().set(slugKey, json, ttl);
            redisTemplate.delete("product:miss:id:" + response.id());
            redisTemplate.delete("product:miss:slug:" + response.slug().trim().toLowerCase());
        } catch (Exception ex) {
            log.warn("Redis cache write skipped for product id={}: {}", response.id(), ex.getMessage());
        }
    }

    public void clearMiss(Long id, String slug) {
        try {
            if (id != null) {
                redisTemplate.delete("product:miss:id:" + id);
            }
            if (slug != null && !slug.isBlank()) {
                redisTemplate.delete("product:miss:slug:" + slug.trim().toLowerCase());
            }
        } catch (Exception ex) {
            log.warn("Redis miss-sentinel clear failed for product id={}: {}", id, ex.getMessage());
        }
    }

    public void evictProduct(Long id, String slug, String previousSlug) {
        try {
            if (id != null) {
                redisTemplate.delete("product:id:" + id);
                redisTemplate.delete("product:miss:id:" + id);
            }
            if (slug != null && !slug.isBlank()) {
                String norm = slug.trim().toLowerCase();
                redisTemplate.delete("product:slug:" + norm);
                redisTemplate.delete("product:miss:slug:" + norm);
            }
            if (previousSlug != null && !previousSlug.isBlank()) {
                String prevNorm = previousSlug.trim().toLowerCase();
                redisTemplate.delete("product:slug:" + prevNorm);
                redisTemplate.delete("product:miss:slug:" + prevNorm);
            }
        } catch (Exception ex) {
            log.warn("Redis cache evict failed for product id={}: {}", id, ex.getMessage());
        }
    }

    private ProductResponse getWithCache(
            String lockSuffix,
            String dataKey,
            String missKey,
            Supplier<ProductResponse> dbLoader
    ) {
        try {
            String cached = redisTemplate.opsForValue().get(dataKey);
            if (cached != null) {
                meterRegistry.counter("product_cache_hits").increment();
                return cacheObjectMapper.readValue(cached, ProductResponse.class);
            }
            if (MISS_SENTINEL.equals(redisTemplate.opsForValue().get(missKey))) {
                meterRegistry.counter("product_cache_negative_hits").increment();
                throw new ProductNotFoundException("Product not found (cached miss): " + lockSuffix);
            }
        } catch (ProductNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            meterRegistry.counter("product_cache_fallback").increment();
            log.warn("Redis read failed for key={}, falling back to DB: {}", dataKey, ex.getMessage());
        }

        String lockKey = "product:lock:" + lockSuffix;
        String lockToken = UUID.randomUUID().toString();
        boolean acquired = tryAcquireLock(lockKey, lockToken);

        if (!acquired) {
            ProductResponse polled = pollCacheBriefly(dataKey);
            if (polled != null) {
                meterRegistry.counter("product_cache_hits").increment();
                return polled;
            }
        }

        try {
            meterRegistry.counter("product_cache_misses").increment();
            ProductResponse loaded = dbLoader.get();
            putProduct(loaded);
            return loaded;
        } catch (ProductNotFoundException ex) {
            writeMissSentinel(missKey);
            throw ex;
        } finally {
            if (acquired) {
                releaseLock(lockKey, lockToken);
            }
        }
    }

    private boolean tryAcquireLock(String lockKey, String lockToken) {
        try {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(
                    lockKey,
                    lockToken,
                    Duration.ofMillis(properties.lockTtlMillis())
            );
            return Boolean.TRUE.equals(ok);
        } catch (Exception ex) {
            log.warn("Redis lock acquire failed for key={}: {}", lockKey, ex.getMessage());
            return false;
        }
    }

    private void releaseLock(String lockKey, String lockToken) {
        try {
            redisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(lockKey), lockToken);
        } catch (Exception ex) {
            log.warn("Redis lock release failed for key={}: {}", lockKey, ex.getMessage());
        }
    }

    private ProductResponse pollCacheBriefly(String dataKey) {
        for (int i = 0; i < 3; i++) {
            try {
                Thread.sleep(35L);
                String cached = redisTemplate.opsForValue().get(dataKey);
                if (cached != null) {
                    return cacheObjectMapper.readValue(cached, ProductResponse.class);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private void writeMissSentinel(String missKey) {
        try {
            redisTemplate.opsForValue().set(
                    missKey,
                    MISS_SENTINEL,
                    Duration.ofSeconds(properties.missingTtlSeconds())
            );
        } catch (Exception ex) {
            log.warn("Redis negative cache write skipped for key={}: {}", missKey, ex.getMessage());
        }
    }

    private Duration jitteredTtl(long baseSeconds) {
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(1L, baseSeconds / 10));
        return Duration.ofSeconds(baseSeconds + jitter);
    }
}
