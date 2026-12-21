package com.assessment.urlshortener.web;

import com.assessment.urlshortener.config.AppProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** The address users see. Set {@code app.base-url} in production, so a forged Host header cannot change it. */
@Component
public class PublicUrl {

    private final String configured;

    public PublicUrl(AppProperties properties) {
        this.configured = properties.baseUrl().replaceAll("/+$", "");
    }

    public String base() {
        return configured.isEmpty()
                ? ServletUriComponentsBuilder.fromCurrentContextPath().toUriString()
                : configured;
    }

    public String shortUrl(String code) {
        return base() + "/" + code;
    }
}
