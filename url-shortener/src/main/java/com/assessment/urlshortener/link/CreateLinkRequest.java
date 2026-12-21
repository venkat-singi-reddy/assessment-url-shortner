package com.assessment.urlshortener.link;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;

public record CreateLinkRequest(
        @NotBlank String url,
        @Pattern(regexp = "[A-Za-z0-9_-]{4,32}",
                message = "must be 4 to 32 letters, digits, hyphens or underscores")
        String customCode,
        Instant expiresAt) {
}
