package com.assessment.urlshortener.link;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * Partial update. Fields left out stay as they are.
 *
 * @param version     version the caller last read; a mismatch means someone else changed the link
 * @param clearExpiry true removes the expiry date, since a missing {@code expiresAt} means "keep it"
 */
public record LinkUpdate(String url, Instant expiresAt, Boolean clearExpiry, @NotNull Long version) {
}
