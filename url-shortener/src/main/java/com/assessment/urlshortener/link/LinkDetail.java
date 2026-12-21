package com.assessment.urlshortener.link;

import java.time.Instant;

public record LinkDetail(
        long id,
        String code,
        String shortUrl,
        String originalUrl,
        Instant createdAt,
        Instant updatedAt,
        Instant expiresAt,
        boolean expired,
        long clicks,
        long version) {
}
