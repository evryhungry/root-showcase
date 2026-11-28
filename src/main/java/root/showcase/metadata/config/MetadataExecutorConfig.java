package root.showcase.metadata.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.Assert;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableConfigurationProperties(MetadataWorkerProperties.class)
public class MetadataExecutorConfig {

    /**
     * 메타데이터 처리 전용 스레드 풀 빈을 생성한다.
     *
     * <p>OAuth 등 다른 {@code @Async} 작업이 쓰는 공용 풀과 분리해, 외부 HTTP 블로킹
     * 워크로드의 풀 크기를 독립적으로 튜닝할 수 있게 한다. 운영 재배포 시 in-flight
     * fetch 가 인터럽트되어 result 키가 미작성·클라이언트가 무기한 {@code pending} 폴링
     * 하는 것을 막기 위해 30s graceful shutdown 을 적용한다.
     *
     * <p>풀 + queue 가 모두 포화돼 task 가 거부될 경우 {@link ThreadPoolExecutor.CallerRunsPolicy}
     * 로 처리한다 — 호출자(스케줄러 스레드)가 직접 job 을 실행해 backpressure 를 만들어
     * worker tick 이 늦어지는 대신 {@code MetadataQueueWorker} 가 이미 Redis 큐에서 popped
     * 한 잔여 jobs 의 손실을 막는다.
     *
     * @param properties {@code app.metadata.worker.*} 설정. 잘못된 값(누락/0/음수/공백)이면
     *                   부팅 단계에서 즉시 실패시켜 yml 오타·미반영을 조기 발견한다.
     * @return {@code metadataTaskExecutor} 이름으로 등록되는 전용 TaskExecutor
     * @throws IllegalArgumentException yml 의 worker properties 가 비정상일 때
     */
    @Bean("metadataTaskExecutor")
    public TaskExecutor metadataTaskExecutor(MetadataWorkerProperties properties) {
        validate(properties);

        MetadataWorkerProperties.Pool pool = properties.pool();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(pool.coreSize());
        executor.setMaxPoolSize(pool.maxSize());
        executor.setQueueCapacity(pool.queueCapacity());
        executor.setThreadNamePrefix(pool.threadNamePrefix());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    /**
     * application.yml 의 {@code app.metadata.worker.*} 값을 사전 검증한다.
     *
     * @param properties 검증 대상 설정
     * @throws IllegalArgumentException 임의 필드가 누락/0/음수/공백일 때
     */
    private static void validate(MetadataWorkerProperties properties) {
        Assert.notNull(properties, "app.metadata.worker 블록이 application.yml 에 없음");
        Assert.isTrue(properties.batchSize() > 0,
                "app.metadata.worker.batch-size 는 양수여야 함 (현재=" + properties.batchSize() + ")");
        Assert.isTrue(properties.fixedDelayMs() > 0,
                "app.metadata.worker.fixed-delay-ms 는 양수여야 함 (현재=" + properties.fixedDelayMs() + ")");
        Assert.isTrue(properties.maxRetries() >= 0,
                "app.metadata.worker.max-retries 는 0 이상이어야 함 (현재=" + properties.maxRetries() + ")");
        Assert.isTrue(properties.maxQueueSize() > 0,
                "app.metadata.worker.max-queue-size 는 양수여야 함 (현재=" + properties.maxQueueSize() + ")");

        MetadataWorkerProperties.Pool pool = properties.pool();
        Assert.notNull(pool, "app.metadata.worker.pool 블록이 application.yml 에 없음");
        Assert.isTrue(pool.coreSize() >= 0,
                "app.metadata.worker.pool.core-size 는 0 이상이어야 함 (현재=" + pool.coreSize() + ")");
        Assert.isTrue(pool.maxSize() > 0,
                "app.metadata.worker.pool.max-size 는 양수여야 함 (현재=" + pool.maxSize() + ")");
        Assert.isTrue(pool.maxSize() >= pool.coreSize(),
                "app.metadata.worker.pool.max-size 는 core-size 이상이어야 함 (max=" + pool.maxSize()
                        + ", core=" + pool.coreSize() + ")");
        Assert.isTrue(pool.queueCapacity() >= 0,
                "app.metadata.worker.pool.queue-capacity 는 0 이상이어야 함 (현재=" + pool.queueCapacity() + ")");
        Assert.hasText(pool.threadNamePrefix(),
                "app.metadata.worker.pool.thread-name-prefix 는 비어있을 수 없음");
    }
}
