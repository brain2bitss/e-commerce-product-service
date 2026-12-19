package com.example.product_service.web.dto;

import java.util.List;

public record KeysetPageResponse<T>(
        List<T> items,
        Long nextCursor,
        boolean hasMore
) {}
