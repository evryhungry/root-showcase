package root.showcase.metadata.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Properties;

@Slf4j
@Component
@RequiredArgsConstructor
public class MetadataEventScheduler {

    private static final String QUEUE_KEY = "metadata:queue";

    private final RedisTemplate<String, String> redisTemplate;
    private final MetadataEventLogger eventLogger;

    /**
     * 30초 주기로 {@code metadata:queue} 길이(LLEN)를 이벤트 로그에 기록한다.
     */
    @Scheduled(fixedDelay = 30_000)
    public void logQueueLength() {
        try {
            Long length = redisTemplate.opsForList().size(QUEUE_KEY);
            eventLogger.recordQueueLength(length == null ? 0L : length);
        } catch (Exception e) {
            log.warn("metadata:queue 길이 조회 실패", e);
        }
    }

    /**
     * 60초 주기로 Redis 메모리 사용량({@code INFO memory})을 이벤트 로그에 기록한다.
     */
    @Scheduled(fixedDelay = 60_000)
    public void logRedisMemory() {
        try {
            Properties info = redisTemplate.execute(
                    (RedisCallback<Properties>) connection -> connection.serverCommands().info("memory"));
            eventLogger.recordRedisMemory(readLong(info, "used_memory"), readLong(info, "maxmemory"));
        } catch (Exception e) {
            log.warn("redis memory 조회 실패", e);
        }
    }

    private static long readLong(Properties info, String key) {
        if (info == null) {
            return 0L;
        }
        String value = info.getProperty(key);
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
