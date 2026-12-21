package com.assessment.urlshortener.link;

import java.time.Instant;

/** A row in the list. It has no original URL on purpose: only the single-link view returns that. */
public record LinkSummary(
        long id,
        String code,
        String shortUrl,
        Instant createdAt,
        Instant expiresAt,
        boolean expired,
        long clicks,
        long version) {
}
