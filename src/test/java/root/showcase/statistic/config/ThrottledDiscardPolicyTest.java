package root.showcase.statistic.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class ThrottledDiscardPolicyTest {

    private static final Duration INTERVAL = Duration.ofSeconds(10);

    private final AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
    private final List<Long> reports = new ArrayList<>();
    private ThrottledDiscardPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new ThrottledDiscardPolicy(INTERVAL, nowNanos::get, reports::add);
    }

    @Test
    void reportsFirstRejectionImmediately() {
        policy.rejectedExecution(() -> { }, null);

        assertThat(reports).containsExactly(1L);
    }

    @Test
    void suppressesReportsWithinInterval() {
        policy.rejectedExecution(() -> { }, null);
        for (int i = 0; i < 500; i++) {
            nowNanos.addAndGet(Duration.ofMillis(10).toNanos());
            policy.rejectedExecution(() -> { }, null);
        }

        assertThat(reports).containsExactly(1L);
        assertThat(policy.totalDropped()).isEqualTo(501);
    }

    @Test
    void reportsAccumulatedCountAfterInterval() {
        policy.rejectedExecution(() -> { }, null);
        policy.rejectedExecution(() -> { }, null);
        policy.rejectedExecution(() -> { }, null);

        nowNanos.addAndGet(INTERVAL.toNanos());
        policy.rejectedExecution(() -> { }, null);

        assertThat(reports).containsExactly(1L, 3L);
        assertThat(policy.totalDropped()).isEqualTo(4);
    }

    @Test
    void doesNotRunRejectedTask() {
        AtomicLong ran = new AtomicLong();

        policy.rejectedExecution(ran::incrementAndGet, null);

        assertThat(ran).hasValue(0);
    }

    @Test
    void eventExecutorUsesThrottledDiscardPolicy() {
        var executor = EventExecutorConfig.createExecutor(1, 1, 1);
        try {
            assertThat(executor.getThreadPoolExecutor().getRejectedExecutionHandler())
                    .isInstanceOf(ThrottledDiscardPolicy.class);
        } finally {
            executor.shutdown();
        }
    }
}
