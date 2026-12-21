package com.assessment.urlshortener.web;

import com.assessment.urlshortener.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Limits link creation per client address in fixed one-minute windows. State is per instance and is
 * discarded every minute, so it cannot grow without bound.
 */
@Component
public class CreateRateLimiter implements HandlerInterceptor {

    private record Window(long minute, ConcurrentMap<String, AtomicInteger> used) {
    }

    private final int limit;
    private final Clock clock;
    private Window window = new Window(-1, new ConcurrentHashMap<>());

    public CreateRateLimiter(AppProperties properties, Clock clock) {
        this.limit = properties.createLimitPerMinute();
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.POST.matches(request.getMethod()) && !tryAcquire(request.getRemoteAddr())) {
            throw new TooManyRequestsException(60 - (clock.instant().getEpochSecond() % 60));
        }
        return true;
    }

    boolean tryAcquire(String client) {
        return current().used().computeIfAbsent(client, c -> new AtomicInteger()).incrementAndGet() <= limit;
    }

    private synchronized Window current() {
        long minute = clock.instant().getEpochSecond() / 60;
        if (window.minute() != minute) {
            window = new Window(minute, new ConcurrentHashMap<>());
        }
        return window;
    }
}
