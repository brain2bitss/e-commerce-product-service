package com.example.product_service.repository;

import com.example.product_service.domain.ProductPriceHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductPriceHistoryRepository extends JpaRepository<ProductPriceHistory, Long> {

    List<ProductPriceHistory> findByVariantIdOrderByChangedAtDesc(Long variantId);
}
