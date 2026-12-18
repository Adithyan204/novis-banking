package com.novis.account.dto;

import java.util.List;

/** Stable JSON shape for paged lists: { content, page, size, totalElements, totalPages }. */
public record PagedResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}
