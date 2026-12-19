package com.example.product_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.cache")
public record CacheProperties(
        @DefaultValue("600") long productTtlSeconds,
        @DefaultValue("60") long missingTtlSeconds,
        @DefaultValue("5000") long lockTtlMillis
) {}
