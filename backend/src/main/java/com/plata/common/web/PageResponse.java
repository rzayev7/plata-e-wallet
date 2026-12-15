package com.plata.common.web;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * The shape every paged endpoint returns.
 *
 * <p>Exists so that paging is part of this API's contract rather than a by-product of whichever
 * Spring Data version is on the classpath. Returning {@code Page} from a controller serializes
 * whatever that version's default happens to be — and that default has already changed once,
 * moving the total count into a nested {@code page} object — which would silently rewrite the
 * JSON clients depend on during a routine upgrade.
 *
 * @param page   zero-based index of this page
 * @param last   whether this is the final page, so a client can stop without arithmetic
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean last
) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isLast());
    }

    /** Builds a response from a page of entities, mapping each element on the way out. */
    public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
        return of(page.map(mapper));
    }
}
