package com.assessment.urlshortener.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.assessment.urlshortener.config.AppProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class ClickRecorderTest {

    private final ClickEventRepository clicks = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @Test
    void dropsAndCountsClicksInsteadOfBlockingWhenTheQueueIsFull() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch databaseIsBack = new CountDownLatch(1);
        when(clicks.save(any())).thenAnswer(call -> {
            started.countDown();
            databaseIsBack.await();
            return null;
        });
        ClickRecorder recorder = recorder(1);

        recorder.record(1, null);   // held by the stuck database
        started.await();
        recorder.record(1, null);   // waits in the queue
        recorder.record(1, null);   // no room left

        assertThat(metrics.counter("clicks.dropped").count()).isEqualTo(1);
        databaseIsBack.countDown();
        recorder.drain();
    }

    @Test
    void aFailedWriteDoesNotReachTheCallerOrStopTheWorker() {
        when(clicks.save(any())).thenThrow(new IllegalStateException("database down"));
        ClickRecorder recorder = recorder(10);

        assertThatCode(() -> {
            recorder.record(1, null);
            recorder.record(1, null);
        }).doesNotThrowAnyException();
        await().until(() -> metrics.counter("clicks.dropped").count() == 2);
    }

    @Test
    void keepsOnlyTheReferrerHost() {
        assertThat(ClickRecorder.hostOf("https://News.example/story?user=1")).isEqualTo("news.example");
        assertThat(ClickRecorder.hostOf("not a url")).isNull();
        assertThat(ClickRecorder.hostOf(null)).isNull();
    }

    private ClickRecorder recorder(int capacity) {
        return new ClickRecorder(clicks, Clock.systemUTC(), metrics, new AppProperties("", 60, capacity));
    }
}
