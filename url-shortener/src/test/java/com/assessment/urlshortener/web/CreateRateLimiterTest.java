package com.assessment.urlshortener.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.assessment.urlshortener.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CreateRateLimiterTest {

    private final Clock clock = mock();
    private final CreateRateLimiter limiter = new CreateRateLimiter(new AppProperties("", 2, 1), clock);

    @BeforeEach
    void time() {
        when(clock.instant()).thenReturn(Instant.parse("2026-01-01T00:00:10Z"));
    }

    @Test
    void limitsEachClientSeparatelyAndResetsEveryMinute() {
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isFalse();
        assertThat(limiter.tryAcquire("b")).isTrue();

        when(clock.instant()).thenReturn(Instant.parse("2026-01-01T00:01:00Z"));
        assertThat(limiter.tryAcquire("a")).isTrue();
    }

    @Test
    void onlyCreationIsLimited() {
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/api/v1/links");
        MockHttpServletRequest read = new MockHttpServletRequest("GET", "/api/v1/links");
        MockHttpServletResponse response = new MockHttpServletResponse();
        limiter.preHandle(post, response, this);
        limiter.preHandle(post, response, this);

        assertThatThrownBy(() -> limiter.preHandle(post, response, this))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(50));
        assertThat(limiter.preHandle(read, response, this)).isTrue();
    }
}
