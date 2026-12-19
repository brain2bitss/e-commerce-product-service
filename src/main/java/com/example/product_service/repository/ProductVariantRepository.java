package com.example.product_service.repository;

import com.example.product_service.domain.ProductVariant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, Long> {

    Optional<ProductVariant> findBySkuCode(String skuCode);

    boolean existsBySkuCode(String skuCode);

    List<ProductVariant> findByProductIdAndDeletedFalse(Long productId);

    List<ProductVariant> findByProductIdInAndDeletedFalse(Collection<Long> productIds);
}
