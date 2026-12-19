package com.example.product_service.repository;

import com.example.product_service.domain.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    Optional<Category> findBySlugAndDeletedFalse(String slug);

    List<Category> findByParentIdAndDeletedFalse(Long parentId);

    boolean existsBySlugAndDeletedFalse(String slug);
}
