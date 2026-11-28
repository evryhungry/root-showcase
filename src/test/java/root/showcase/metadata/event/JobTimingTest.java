package root.showcase.metadata.event;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JobTimingTest {

    private static final Instant STARTED_AT = Instant.parse("2026-10-06T09:00:03Z");

    @Test
    void of_withEnqueuedAt_computesQueueWaitAndTotal() {
        long enqueuedAt = Instant.parse("2026-10-06T09:00:00Z").toEpochMilli();

        JobTiming timing = JobTiming.of(enqueuedAt, STARTED_AT, Duration.ofMillis(2000), 2);

        assertThat(timing.queueWaitMs()).isEqualTo(3000L);
        assertThat(timing.processingMs()).isEqualTo(2000L);
        assertThat(timing.totalMs()).isEqualTo(5000L);
        assertThat(timing.attempts()).isEqualTo(2);
    }

    @Test
    void of_withoutEnqueuedAt_leavesQueueWaitAndTotalUnmeasured() {
        JobTiming timing = JobTiming.of(null, STARTED_AT, Duration.ofMillis(1500), 1);

        assertThat(timing.queueWaitMs()).isNull();
        assertThat(timing.totalMs()).isNull();
        assertThat(timing.processingMs()).isEqualTo(1500L);
        assertThat(timing.attempts()).isEqualTo(1);
    }

    @Test
    void of_enqueuedAfterStart_clampsQueueWaitToZero() {
        long enqueuedAt = STARTED_AT.plusMillis(50).toEpochMilli(); // 시계 차이로 enqueue가 더 늦게 찍힌 경우

        JobTiming timing = JobTiming.of(enqueuedAt, STARTED_AT, Duration.ofMillis(800), 1);

        assertThat(timing.queueWaitMs()).isZero();
        assertThat(timing.totalMs()).isEqualTo(800L);
    }
}
