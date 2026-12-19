package com.example.product_service.repository;

import com.example.product_service.domain.Product;
import com.example.product_service.domain.ProductStatus;
import com.example.product_service.domain.ProductVariant;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import java.math.BigDecimal;
import org.springframework.data.jpa.domain.Specification;

public final class ProductSpecifications {

    private ProductSpecifications() {}

    private static Specification<Product> noop() {
        return (root, query, cb) -> cb.conjunction();
    }

    public static Specification<Product> isActive() {
        return (root, query, cb) -> cb.isFalse(root.get("deleted"));
    }

    public static Specification<Product> afterCursor(Long afterId) {
        if (afterId == null) {
            return noop();
        }
        return (root, query, cb) -> cb.greaterThan(root.get("id"), afterId);
    }

    public static Specification<Product> hasCategoryId(Long categoryId) {
        if (categoryId == null) {
            return noop();
        }
        return (root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId);
    }

    public static Specification<Product> hasBrand(String brand) {
        if (brand == null || brand.isBlank()) {
            return noop();
        }
        return (root, query, cb) ->
                cb.equal(cb.lower(root.get("brand")), brand.trim().toLowerCase());
    }

    public static Specification<Product> hasStatus(ProductStatus status) {
        if (status == null) {
            return noop();
        }
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<Product> keywordMatches(String q) {
        if (q == null || q.isBlank()) {
            return noop();
        }
        String pattern = "%" + q.trim().toLowerCase() + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("name")), pattern),
                cb.like(cb.lower(root.get("brand")), pattern),
                cb.like(cb.lower(root.get("description")), pattern)
        );
    }

    public static Specification<Product> priceBetween(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice == null && maxPrice == null) {
            return noop();
        }
        return (root, query, cb) -> {
            query.distinct(true);
            Join<Product, ProductVariant> variantJoin = root.join("variants", JoinType.INNER);
            var predicate = cb.isFalse(variantJoin.get("deleted"));
            if (minPrice != null) {
                predicate = cb.and(predicate, cb.greaterThanOrEqualTo(variantJoin.get("price"), minPrice));
            }
            if (maxPrice != null) {
                predicate = cb.and(predicate, cb.lessThanOrEqualTo(variantJoin.get("price"), maxPrice));
            }
            return predicate;
        };
    }
}
