package com.example.product_service.service;

import com.example.product_service.domain.Category;
import com.example.product_service.domain.Product;
import com.example.product_service.domain.ProductPriceHistory;
import com.example.product_service.domain.ProductStatus;
import com.example.product_service.domain.ProductVariant;
import com.example.product_service.exception.CategoryNotFoundException;
import com.example.product_service.exception.DuplicateResourceException;
import com.example.product_service.exception.ProductNotFoundException;
import com.example.product_service.repository.CategoryRepository;
import com.example.product_service.repository.ProductPriceHistoryRepository;
import com.example.product_service.repository.ProductRepository;
import com.example.product_service.repository.ProductSpecifications;
import com.example.product_service.repository.ProductVariantRepository;
import com.example.product_service.web.dto.KeysetPageResponse;
import com.example.product_service.web.dto.ProductRequest;
import com.example.product_service.web.dto.ProductResponse;
import com.example.product_service.web.dto.VariantRequest;
import com.example.product_service.web.dto.VariantResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final int PRICE_SCALE = 4;

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ProductVariantRepository variantRepository;
    private final ProductPriceHistoryRepository priceHistoryRepository;
    private final ProductCacheService cacheService;
    private final TextSanitizer textSanitizer;
    private final OutboxEventService outboxEventService;

    @Transactional(readOnly = true)
    public List<ProductResponse> findAll() {
        return productRepository.findAllActiveWithDetails().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public KeysetPageResponse<ProductResponse> searchKeyset(
            Long afterId,
            int size,
            Long categoryId,
            String brand,
            ProductStatus status,
            String q,
            BigDecimal minPrice,
            BigDecimal maxPrice
    ) {
        int safeSize = Math.min(Math.max(size, 1), 100);

        Specification<Product> spec = Specification.where(ProductSpecifications.isActive())
                .and(ProductSpecifications.afterCursor(afterId))
                .and(ProductSpecifications.hasCategoryId(categoryId))
                .and(ProductSpecifications.hasBrand(brand))
                .and(ProductSpecifications.hasStatus(status))
                .and(ProductSpecifications.keywordMatches(q))
                .and(ProductSpecifications.priceBetween(minPrice, maxPrice));

        List<Product> fetched = productRepository.findAll(
                spec,
                PageRequest.of(0, safeSize + 1, Sort.by(Sort.Direction.ASC, "id"))
        ).getContent();

        boolean hasMore = fetched.size() > safeSize;
        List<Product> pageItems = hasMore ? fetched.subList(0, safeSize) : fetched;

        if (pageItems.isEmpty()) {
            return new KeysetPageResponse<>(List.of(), null, false);
        }

        List<Long> productIds = pageItems.stream().map(Product::getId).toList();
        Map<Long, List<ProductVariant>> variantsByProductId = variantRepository
                .findByProductIdInAndDeletedFalse(productIds)
                .stream()
                .collect(Collectors.groupingBy(v -> v.getProduct().getId()));

        List<ProductResponse> responses = pageItems.stream()
                .map(p -> toResponseWithVariants(p, variantsByProductId.getOrDefault(p.getId(), List.of())))
                .toList();

        Long nextCursor = hasMore ? pageItems.get(pageItems.size() - 1).getId() : null;
        return new KeysetPageResponse<>(responses, nextCursor, hasMore);
    }

    private ProductResponse toResponseWithVariants(Product product, List<ProductVariant> variants) {
        List<VariantResponse> variantResponses = variants.stream()
                .map(v -> new VariantResponse(
                        v.getId(),
                        v.getSkuCode(),
                        v.getPrice(),
                        v.getCurrency(),
                        v.getStockQuantity(),
                        v.getAttributes(),
                        v.getVersion(),
                        v.getCreatedAt(),
                        v.getUpdatedAt()
                ))
                .toList();

        return new ProductResponse(
                product.getId(),
                product.getCategory().getId(),
                product.getCategory().getName(),
                product.getName(),
                product.getSlug(),
                product.getBrand(),
                product.getDescription(),
                product.getStatus(),
                variantResponses,
                product.getVersion(),
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public ProductResponse getById(Long id) {
        return cacheService.getByIdWithCache(id, () -> {
            Product product = productRepository.findActiveByIdWithDetails(id)
                    .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + id));
            return toResponse(product);
        });
    }

    @Transactional(readOnly = true)
    public ProductResponse getBySlug(String slug) {
        return cacheService.getBySlugWithCache(slug, () -> {
            Product product = productRepository.findActiveBySlugWithDetails(slug)
                    .orElseThrow(() -> new ProductNotFoundException("Product not found with slug: " + slug));
            return toResponse(product);
        });
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        Category category = findActiveCategory(request.categoryId());
        String normalizedSlug = request.slug().trim();

        if (productRepository.existsBySlugAndDeletedFalse(normalizedSlug)) {
            throw new DuplicateResourceException("Active product already exists with slug: " + normalizedSlug);
        }

        validateUniqueSkusInRequest(request.variants());
        for (VariantRequest vReq : request.variants()) {
            String normalizedSku = vReq.skuCode().trim();
            if (variantRepository.existsBySkuCode(normalizedSku)) {
                throw new DuplicateResourceException("SKU code already exists: " + normalizedSku);
            }
        }

        Product product = new Product();
        product.setCategory(category);
        product.setName(request.name().trim());
        product.setSlug(normalizedSlug);
        product.setBrand(request.brand() != null ? request.brand().trim() : null);
        product.setDescription(textSanitizer.sanitizePlainDescription(request.description()));
        product.setStatus(request.status() != null ? request.status() : ProductStatus.DRAFT);

        Product savedProduct = productRepository.save(product);

        for (VariantRequest vReq : request.variants()) {
            BigDecimal price = normalizePrice(vReq.price());
            String currency = vReq.currency().trim().toUpperCase();

            ProductVariant variant = new ProductVariant();
            variant.setProduct(savedProduct);
            variant.setSkuCode(vReq.skuCode().trim());
            variant.setPrice(price);
            variant.setCurrency(currency);
            variant.setStockQuantity(vReq.stockQuantity());
            variant.setAttributes(copyAttributes(vReq.attributes()));
            ProductVariant savedVariant = variantRepository.save(variant);
            savedProduct.addVariant(savedVariant);

            recordPriceHistory(savedVariant, BigDecimal.ZERO, price, currency, "system:create");
        }

        ProductResponse response = toResponse(savedProduct);
        cacheService.clearMiss(savedProduct.getId(), savedProduct.getSlug());
        outboxEventService.enqueue("PRODUCT", String.valueOf(savedProduct.getId()), "PRODUCT_CREATED", response);
        return response;
    }

    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = productRepository.findActiveByIdWithDetails(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + id));

        Category category = findActiveCategory(request.categoryId());
        String normalizedSlug = request.slug().trim();

        productRepository.findBySlugAndDeletedFalse(normalizedSlug)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException("Active product already exists with slug: " + normalizedSlug);
                });

        validateUniqueSkusInRequest(request.variants());

        Map<String, ProductVariant> existingBySku = product.getVariants().stream()
                .filter(v -> !v.isDeleted())
                .collect(Collectors.toMap(ProductVariant::getSkuCode, Function.identity()));

        Set<String> requestedSkus = request.variants().stream()
                .map(v -> v.skuCode().trim())
                .collect(Collectors.toSet());

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (ProductVariant existingVariant : existingBySku.values()) {
            if (!requestedSkus.contains(existingVariant.getSkuCode())) {
                existingVariant.setDeleted(true);
                existingVariant.setDeletedAt(now);
            }
        }

        for (VariantRequest vReq : request.variants()) {
            String normalizedSku = vReq.skuCode().trim();
            BigDecimal newPrice = normalizePrice(vReq.price());
            String normalizedCurrency = vReq.currency().trim().toUpperCase();

            ProductVariant existingVariant = existingBySku.get(normalizedSku);
            if (existingVariant != null) {
                BigDecimal oldPrice = normalizePrice(existingVariant.getPrice());
                if (oldPrice.compareTo(newPrice) != 0) {
                    recordPriceHistory(existingVariant, oldPrice, newPrice, normalizedCurrency, "system:update");
                }
                existingVariant.setPrice(newPrice);
                existingVariant.setCurrency(normalizedCurrency);
                existingVariant.setStockQuantity(vReq.stockQuantity());
                existingVariant.setAttributes(copyAttributes(vReq.attributes()));
            } else {
                if (variantRepository.existsBySkuCode(normalizedSku)) {
                    throw new DuplicateResourceException("SKU code already exists: " + normalizedSku);
                }
                ProductVariant newVariant = new ProductVariant();
                newVariant.setProduct(product);
                newVariant.setSkuCode(normalizedSku);
                newVariant.setPrice(newPrice);
                newVariant.setCurrency(normalizedCurrency);
                newVariant.setStockQuantity(vReq.stockQuantity());
                newVariant.setAttributes(copyAttributes(vReq.attributes()));
                ProductVariant savedVariant = variantRepository.save(newVariant);
                product.addVariant(savedVariant);

                recordPriceHistory(savedVariant, BigDecimal.ZERO, newPrice, normalizedCurrency, "system:update");
            }
        }

        String previousSlug = product.getSlug();
        product.setCategory(category);
        product.setName(request.name().trim());
        product.setSlug(normalizedSlug);
        product.setBrand(request.brand() != null ? request.brand().trim() : null);
        product.setDescription(textSanitizer.sanitizePlainDescription(request.description()));
        if (request.status() != null) {
            product.setStatus(request.status());
        }

        Product updated = productRepository.save(product);
        ProductResponse response = toResponse(updated);
        cacheService.evictProduct(updated.getId(), updated.getSlug(), previousSlug);
        outboxEventService.enqueue("PRODUCT", String.valueOf(updated.getId()), "PRODUCT_UPDATED", response);
        return response;
    }

    @Transactional
    public void softDelete(Long id) {
        Product product = productRepository.findActiveByIdWithDetails(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + id));

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        product.setDeleted(true);
        product.setDeletedAt(now);

        for (ProductVariant variant : product.getVariants()) {
            if (!variant.isDeleted()) {
                variant.setDeleted(true);
                variant.setDeletedAt(now);
            }
        }

        productRepository.save(product);
        cacheService.evictProduct(product.getId(), product.getSlug(), null);
        outboxEventService.enqueue("PRODUCT", String.valueOf(product.getId()), "PRODUCT_DELETED", product.getId());
    }

    private Category findActiveCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .filter(c -> !c.isDeleted())
                .orElseThrow(() -> new CategoryNotFoundException("Active category not found with id: " + categoryId));
    }

    private void validateUniqueSkusInRequest(List<VariantRequest> variants) {
        long distinctCount = variants.stream()
                .map(v -> v.skuCode().trim())
                .distinct()
                .count();
        if (distinctCount != variants.size()) {
            throw new DuplicateResourceException("Duplicate SKU codes found within the same product request");
        }
    }

    private void recordPriceHistory(
            ProductVariant variant,
            BigDecimal oldPrice,
            BigDecimal newPrice,
            String currency,
            String changedBy
    ) {
        ProductPriceHistory history = new ProductPriceHistory();
        history.setVariant(variant);
        history.setOldPrice(oldPrice);
        history.setNewPrice(newPrice);
        history.setCurrency(currency);
        history.setChangedBy(changedBy);
        priceHistoryRepository.save(history);
    }

    private BigDecimal normalizePrice(BigDecimal price) {
        return price.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private Map<String, Object> copyAttributes(Map<String, Object> attributes) {
        return attributes == null ? new LinkedHashMap<>() : new LinkedHashMap<>(attributes);
    }

    private ProductResponse toResponse(Product product) {
        List<VariantResponse> variantResponses = product.getVariants().stream()
                .filter(v -> !v.isDeleted())
                .map(v -> new VariantResponse(
                        v.getId(),
                        v.getSkuCode(),
                        v.getPrice(),
                        v.getCurrency(),
                        v.getStockQuantity(),
                        v.getAttributes(),
                        v.getVersion(),
                        v.getCreatedAt(),
                        v.getUpdatedAt()
                ))
                .toList();

        return new ProductResponse(
                product.getId(),
                product.getCategory().getId(),
                product.getCategory().getName(),
                product.getName(),
                product.getSlug(),
                product.getBrand(),
                product.getDescription(),
                product.getStatus(),
                variantResponses,
                product.getVersion(),
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }
}
