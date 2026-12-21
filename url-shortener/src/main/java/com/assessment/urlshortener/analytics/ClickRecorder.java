package com.assessment.urlshortener.analytics;

import com.assessment.urlshortener.config.AppProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stores clicks in the background. A redirect never waits for analytics and never fails because of
 * them: when the queue is full the click is dropped and counted in {@code clicks.dropped}.
 */
@Component
public class ClickRecorder {

    private static final Logger log = LoggerFactory.getLogger(ClickRecorder.class);
    private static final int MAX_HOST_LENGTH = 255;

    private final ClickEventRepository clicks;
    private final Clock clock;
    private final Counter dropped;
    private final ThreadPoolExecutor worker;

    public ClickRecorder(ClickEventRepository clicks, Clock clock, MeterRegistry metrics, AppProperties properties) {
        this.clicks = clicks;
        this.clock = clock;
        this.dropped = metrics.counter("clicks.dropped");
        this.worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(properties.clickQueueCapacity()),
                Thread.ofPlatform().name("click-recorder").factory());
    }

    public void record(long linkId, String referrer) {
        Instant clickedAt = clock.instant();
        try {
            worker.execute(() -> save(new ClickEvent(linkId, clickedAt, hostOf(referrer))));
        } catch (RejectedExecutionException e) {
            dropped.increment();
        }
    }

    private void save(ClickEvent click) {
        try {
            clicks.save(click);
        } catch (RuntimeException e) {
            // For example, the link was deleted between the redirect and this write.
            dropped.increment();
            log.warn("Click not stored: {}", e.getMessage());
        }
    }

    /** Keeps only the host, because a full referrer can carry personal data in its path or query. */
    static String hostOf(String referrer) {
        if (referrer == null) {
            return null;
        }
        try {
            String host = URI.create(referrer).getHost();
            return host == null || host.length() > MAX_HOST_LENGTH ? null : host.toLowerCase();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @PreDestroy
    void drain() throws InterruptedException {
        worker.shutdown();
        if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
            log.warn("Stopped with {} clicks not stored", worker.shutdownNow().size());
        }
    }
}
