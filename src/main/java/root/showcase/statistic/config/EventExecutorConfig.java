package root.showcase.statistic.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;

@Configuration
public class EventExecutorConfig {

    private static final int CORE_POOL_SIZE = 2;
    private static final int MAX_POOL_SIZE = 4;
    private static final int QUEUE_CAPACITY = 1000;
    private static final Duration DROP_REPORT_INTERVAL = Duration.ofSeconds(10);

    /**
     * 사용자 행동 이벤트 저장 전용 스레드 풀 빈을 생성한다.
     *
     * <p>이름 없는 {@code @Async}는 {@code metadataTaskExecutor}·{@code taskScheduler}가 함께 존재해
     * 기본 실행기를 고르지 못하고 작업마다 스레드를 새로 만드는 {@code SimpleAsyncTaskExecutor}로
     * 떨어지므로, 크기가 고정된 전용 풀을 명시적으로 지정한다.
     *
     * @return {@code eventTaskExecutor} 이름으로 등록되는 전용 실행기
     */
    @Bean("eventTaskExecutor")
    public ThreadPoolTaskExecutor eventTaskExecutor() {
        return createExecutor(CORE_POOL_SIZE, MAX_POOL_SIZE, QUEUE_CAPACITY);
    }

    /**
     * 주어진 크기로 이벤트 저장용 실행기를 생성한다. 풀과 큐가 모두 포화되면 예외 대신 이벤트를 버려
     * 통계 저장 지연이 API 요청 스레드로 번지지 않게 하고, 경고 로그는 폭주 시 로그가 넘치지 않도록
     * {@link ThrottledDiscardPolicy}로 일정 간격마다 누적 건수만 남긴다.
     *
     * @param corePoolSize  기본 스레드 수
     * @param maxPoolSize   최대 스레드 수
     * @param queueCapacity 대기 큐 크기
     * @return 초기화된 실행기
     */
    static ThreadPoolTaskExecutor createExecutor(int corePoolSize, int maxPoolSize, int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("event-async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler(new ThrottledDiscardPolicy(DROP_REPORT_INTERVAL));
        executor.initialize();
        return executor;
    }
}
