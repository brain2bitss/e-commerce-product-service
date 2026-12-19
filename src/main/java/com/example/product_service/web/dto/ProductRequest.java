package com.example.product_service.web.dto;

import com.example.product_service.domain.ProductStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ProductRequest(
        @NotNull(message = "Category ID is required")
        Long categoryId,

        @NotBlank(message = "Product name is required")
        @Size(max = 200, message = "Product name must be at most 200 characters")
        String name,

        @NotBlank(message = "Product slug is required")
        @Size(max = 220, message = "Product slug must be at most 220 characters")
        String slug,

        @Size(max = 120, message = "Brand must be at most 120 characters")
        String brand,

        String description,

        ProductStatus status,

        @NotEmpty(message = "At least one product variant is required")
        @Valid
        List<VariantRequest> variants
) {
}
