package com.example.product_service.web.dto;

import com.example.product_service.domain.ProductStatus;
import java.time.OffsetDateTime;
import java.util.List;

public record ProductResponse(
        Long id,
        Long categoryId,
        String categoryName,
        String name,
        String slug,
        String brand,
        String description,
        ProductStatus status,
        List<VariantResponse> variants,
        Long version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
