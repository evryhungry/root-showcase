package root.showcase.statistic.service;

import root.showcase.statistic.config.EventExecutorConfig;
import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.entity.RootEvent;
import root.showcase.statistic.repo.RootEventRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(RootEventServiceAsyncTest.AsyncConfig.class)
class RootEventServiceAsyncTest {

    @EnableAsync
    @Import({RootEventService.class, RootEventWriter.class, EventExecutorConfig.class})
    static class AsyncConfig {
    }

    @Autowired
    private RootEventService rootEventService;

    @MockBean
    private RootEventRepo rootEventRepo;

    @MockBean
    private RedisTemplate<String, String> redisTemplate;

    @Test
    void record_runsOnEventThreadNotCallerThread() {
        CompletableFuture<String> savingThread = new CompletableFuture<>();
        doAnswer(inv -> {
            savingThread.complete(Thread.currentThread().getName());
            return inv.getArgument(0);
        }).when(rootEventRepo).save(any(RootEvent.class));

        rootEventService.record(UUID.randomUUID(), EventType.SEARCH);

        assertThat(savingThread.orTimeout(5, TimeUnit.SECONDS).join())
                .startsWith("event-async-")
                .isNotEqualTo(Thread.currentThread().getName());
    }

    @Test
    void record_returnsImmediatelyEvenWhenDbIsSlow() {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch saved = new CountDownLatch(1);
        doAnswer(inv -> {
            release.await(5, TimeUnit.SECONDS);
            saved.countDown();
            return inv.getArgument(0);
        }).when(rootEventRepo).save(any(RootEvent.class));

        long start = System.nanoTime();
        rootEventService.record(UUID.randomUUID(), EventType.SHOW_HOME);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(elapsedMs).isLessThan(500);
        assertThat(saved.getCount()).isEqualTo(1); // 호출이 끝났을 때 저장은 아직 진행 중
        release.countDown();
    }

    @Test
    void record_doesNotPropagateDbFailureToCaller() throws Exception {
        CountDownLatch attempted = new CountDownLatch(1);
        doAnswer(inv -> {
            attempted.countDown();
            throw new RuntimeException("db down");
        }).when(rootEventRepo).save(any(RootEvent.class));

        assertThatCode(() -> rootEventService.record(UUID.randomUUID(), EventType.CREATE_FOLDER))
                .doesNotThrowAnyException();
        assertThat(attempted.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void record_keepsCallTimeAsOccurredAtEvenWhenSaveIsDelayed() throws Exception {
        CompletableFuture<RootEvent> savedEvent = new CompletableFuture<>();
        doAnswer(inv -> {
            Thread.sleep(300); // 큐 대기·DB 지연 상황
            savedEvent.complete(inv.getArgument(0));
            return inv.getArgument(0);
        }).when(rootEventRepo).save(any(RootEvent.class));

        rootEventService.record(UUID.randomUUID(), EventType.SHOW_FOLDER);
        Instant returnedAt = Instant.now();

        RootEvent saved = savedEvent.orTimeout(5, TimeUnit.SECONDS).join();
        assertThat(saved.getTimestamp()).isBeforeOrEqualTo(returnedAt);
    }
}
