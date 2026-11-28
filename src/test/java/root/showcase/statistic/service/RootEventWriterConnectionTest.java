package root.showcase.statistic.service;

import root.showcase.statistic.config.EventExecutorConfig;
import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.repo.RootEventRepo;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE) // 실제 Hikari 풀로 커넥션 점유를 측정
@ActiveProfiles("test")
@Import({RootEventWriter.class, EventExecutorConfig.class, RootEventWriterConnectionTest.AsyncConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RootEventWriterConnectionTest {

    @EnableAsync
    static class AsyncConfig {
    }

    @Autowired
    private RootEventWriter rootEventWriter;

    @Autowired
    private RootEventRepo rootEventRepo;

    @Autowired
    private DataSource dataSource;

    @MockBean
    private RedisTemplate<String, String> redisTemplate;

    @AfterEach
    void tearDown() {
        rootEventRepo.deleteAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    void write_doesNotHoldDbConnectionWhileWaitingForRedis() throws Exception {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        CountDownLatch inRedis = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            inRedis.countDown();
            release.await(5, TimeUnit.SECONDS); // Redis 지연·타임아웃 상황
            return true;
        });
        HikariPoolMXBean pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();

        rootEventWriter.write(UUID.randomUUID(), EventType.SEARCH, Instant.now());

        assertThat(inRedis.await(5, TimeUnit.SECONDS)).isTrue();
        int activeWhileWaitingRedis = pool.getActiveConnections();
        release.countDown();

        assertThat(activeWhileWaitingRedis).isZero();
        await().atMost(Duration.ofSeconds(5)).until(() -> rootEventRepo.count() == 1);
    }
}
