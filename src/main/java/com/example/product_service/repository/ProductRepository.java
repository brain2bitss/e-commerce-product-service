package com.example.product_service.repository;

import com.example.product_service.domain.Product;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository
        extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    @Override
    @EntityGraph(attributePaths = {"category"})
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    Optional<Product> findBySlugAndDeletedFalse(String slug);

    boolean existsBySlugAndDeletedFalse(String slug);

    @Query("""
            SELECT p FROM Product p
            JOIN FETCH p.category c
            LEFT JOIN FETCH p.variants v
            WHERE p.id = :id AND p.deleted = false
            """)
    Optional<Product> findActiveByIdWithDetails(@Param("id") Long id);

    @Query("""
            SELECT p FROM Product p
            JOIN FETCH p.category c
            LEFT JOIN FETCH p.variants v
            WHERE p.slug = :slug AND p.deleted = false
            """)
    Optional<Product> findActiveBySlugWithDetails(@Param("slug") String slug);

    @Query("""
            SELECT DISTINCT p FROM Product p
            JOIN FETCH p.category c
            LEFT JOIN FETCH p.variants v
            WHERE p.deleted = false
            ORDER BY p.id ASC
            """)
    List<Product> findAllActiveWithDetails();
}
