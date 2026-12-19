package com.example.product_service.web.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

public record VariantResponse(
        Long id,
        String skuCode,
        BigDecimal price,
        String currency,
        Integer stockQuantity,
        Map<String, Object> attributes,
        Long version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
