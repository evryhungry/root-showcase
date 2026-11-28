package root.showcase.metadata.event;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Properties;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetadataEventSchedulerTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private ListOperations<String, String> listOperations;
    @Mock
    private MetadataEventLogger eventLogger;

    private MetadataEventScheduler scheduler;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        scheduler = new MetadataEventScheduler(redisTemplate, eventLogger);
    }

    @Test
    void logQueueLength_passesLlenResultToLogger() {
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.size("metadata:queue")).thenReturn(42L);

        scheduler.logQueueLength();

        verify(eventLogger).recordQueueLength(42L);
    }

    @Test
    void logQueueLength_passesZero_whenQueueAbsent() {
        when(redisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.size("metadata:queue")).thenReturn(null);

        scheduler.logQueueLength();

        verify(eventLogger).recordQueueLength(0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void logRedisMemory_parsesInfoAndPassesToLogger() {
        Properties info = new Properties();
        info.setProperty("used_memory", "1048576");
        info.setProperty("maxmemory", "536870912");
        when(redisTemplate.execute(any(RedisCallback.class))).thenReturn(info);

        scheduler.logRedisMemory();

        verify(eventLogger).recordRedisMemory(1048576L, 536870912L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void logRedisMemory_treatsMissingMaxmemoryAsZero() {
        Properties info = new Properties();
        info.setProperty("used_memory", "1048576");
        when(redisTemplate.execute(any(RedisCallback.class))).thenReturn(info);

        scheduler.logRedisMemory();

        verify(eventLogger).recordRedisMemory(1048576L, 0L);
    }
}
