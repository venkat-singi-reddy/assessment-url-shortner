package com.assessment.urlshortener.link;

import java.util.List;

public record LinkPage(List<LinkSummary> items, int page, int size, long totalItems, int totalPages) {
}
