package root.showcase.statistic.config;

import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.service.RootEventWriter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class EventExecutorConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EventExecutorConfig.class);

    @Test
    void registersBoundedEventTaskExecutor() {
        runner.run(ctx -> {
            assertThat(ctx).hasBean("eventTaskExecutor");
            ThreadPoolTaskExecutor executor = ctx.getBean("eventTaskExecutor", ThreadPoolTaskExecutor.class);
            assertThat(executor.getCorePoolSize()).isEqualTo(2);
            assertThat(executor.getMaxPoolSize()).isEqualTo(4);
            assertThat(executor.getQueueCapacity()).isEqualTo(1000);
            assertThat(executor.getThreadNamePrefix()).isEqualTo("event-async-");
        });
    }

    @Test
    void discardsRejectedTasksWithoutThrowing_soApiIsNotAffectedWhenSaturated() throws Exception {
        ThreadPoolTaskExecutor executor = EventExecutorConfig.createExecutor(1, 1, 1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean rejectedTaskRan = new AtomicBoolean(false);
        try {
            executor.execute(() -> awaitQuietly(release)); // 워커 점유
            executor.execute(() -> awaitQuietly(release)); // 큐 점유

            assertThatCode(() -> executor.execute(() -> rejectedTaskRan.set(true))).doesNotThrowAnyException();
        } finally {
            release.countDown();
            executor.shutdown(); // 대기 중인 작업이 끝날 때까지 기다린다
        }

        ThreadPoolExecutor pool = executor.getThreadPoolExecutor();
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        assertThat(pool.getCompletedTaskCount()).isEqualTo(2);
        assertThat(rejectedTaskRan).isFalse();
    }

    @Test
    void rootEventWriterUsesEventTaskExecutor() throws Exception {
        Async async = RootEventWriter.class
                .getMethod("write", UUID.class, EventType.class, Instant.class)
                .getAnnotation(Async.class);

        assertThat(async).isNotNull();
        assertThat(async.value()).isEqualTo("eventTaskExecutor");
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
