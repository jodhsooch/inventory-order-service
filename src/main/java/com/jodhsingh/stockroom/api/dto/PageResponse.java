package com.jodhsingh.stockroom.api.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/** Stable page envelope, so the API contract does not leak Spring Data internals. */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
