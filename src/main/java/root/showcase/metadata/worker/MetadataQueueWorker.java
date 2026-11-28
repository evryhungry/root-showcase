package root.showcase.metadata.worker;

import root.showcase.metadata.config.MetadataWorkerProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;


@Component
@RequiredArgsConstructor
public class MetadataQueueWorker {

    private static final String QUEUE_KEY = "metadata:queue";

    private final RedisTemplate<String, String> redisTemplate;
    private final MetadataAsyncProcessor asyncProcessor;
    private final MetadataWorkerProperties properties;

    /**
     * 큐에서 최대 {@code batch-size} 개 작업을 단일 round-trip 으로 꺼내 비동기 처리에 위임한다.
     *
     * <p>FIFO 유지: {@code leftPush} 로 들어간 작업을 {@code rightPop(key, count)} (Redis 6.2+)
     * 로 가장 오래된 것부터 꺼낸다. 큐가 비어있으면 즉시 종료해 다음 틱을 기다린다.
     */
    @Scheduled(fixedDelayString = "${app.metadata.worker.fixed-delay-ms:1000}")
    public void processQueueBatchAsync() {
        int batchSize = properties.batchSize();
        List<String> jobs = redisTemplate.opsForList().rightPop(QUEUE_KEY, batchSize);
        if (jobs == null || jobs.isEmpty()) {
            return;
        }
        for (String jobJson : jobs) {
            asyncProcessor.processJobAsync(jobJson);
        }
    }
}
