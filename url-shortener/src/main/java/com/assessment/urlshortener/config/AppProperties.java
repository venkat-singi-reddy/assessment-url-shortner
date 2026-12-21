package com.assessment.urlshortener.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app")
public record AppProperties(
        @DefaultValue("") String baseUrl,
        @Min(1) @DefaultValue("60") int createLimitPerMinute,
        @Min(1) @DefaultValue("10000") int clickQueueCapacity) {
}
