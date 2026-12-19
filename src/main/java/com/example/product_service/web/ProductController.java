package com.example.product_service.web;

import com.example.product_service.domain.ProductStatus;
import com.example.product_service.service.IdempotencyService;
import com.example.product_service.service.ProductService;
import com.example.product_service.web.dto.KeysetPageResponse;
import com.example.product_service.web.dto.ProductRequest;
import com.example.product_service.web.dto.ProductResponse;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;
    private final IdempotencyService idempotencyService;

    @GetMapping
    public ResponseEntity<List<ProductResponse>> list() {
        return ResponseEntity.ok(productService.findAll());
    }

    @GetMapping("/search")
    public ResponseEntity<KeysetPageResponse<ProductResponse>> search(
            @RequestParam(required = false) Long afterId,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) ProductStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice
    ) {
        return ResponseEntity.ok(
                productService.searchKeyset(afterId, size, categoryId, brand, status, q, minPrice, maxPrice)
        );
    }

    @PostMapping
    public ResponseEntity<ProductResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ProductRequest request
    ) {
        var result = idempotencyService.execute(
                idempotencyKey,
                "POST",
                "/api/v1/products",
                request,
                ProductResponse.class,
                201,
                () -> productService.create(request)
        );
        if (result.replayed()) {
            return ResponseEntity.status(result.statusCode()).body(result.body());
        }
        URI location = URI.create("/api/v1/products/" + result.body().id());
        return ResponseEntity.created(location).body(result.body());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(productService.getById(id));
    }

    @GetMapping("/slug/{slug}")
    public ResponseEntity<ProductResponse> getBySlug(@PathVariable String slug) {
        return ResponseEntity.ok(productService.getBySlug(slug));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ProductResponse> update(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ProductRequest request
    ) {
        var result = idempotencyService.execute(
                idempotencyKey,
                "PUT",
                "/api/v1/products/" + id,
                request,
                ProductResponse.class,
                200,
                () -> productService.update(id, request)
        );
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        productService.softDelete(id);
        return ResponseEntity.noContent().build();
    }
}
