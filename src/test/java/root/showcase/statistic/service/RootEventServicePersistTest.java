package root.showcase.statistic.service;

import root.showcase.statistic.config.EventExecutorConfig;
import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.repo.RootEventRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@DataJpaTest
@ActiveProfiles("test")
@Import({RootEventService.class, RootEventWriter.class, EventExecutorConfig.class, RootEventServicePersistTest.AsyncConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RootEventServicePersistTest {

    @EnableAsync
    static class AsyncConfig {
    }

    @Autowired
    private RootEventService rootEventService;

    @Autowired
    private RootEventRepo rootEventRepo;

    @MockBean
    private RedisTemplate<String, String> redisTemplate;

    @Test
    void record_commitsInItsOwnTransactionOnEventThread() {
        UUID userId = UUID.randomUUID();

        rootEventService.record(userId, EventType.VIEW_FOLDER_CONTENT);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(rootEventRepo.findAll())
                        .anySatisfy(e -> {
                            assertThat(e.getUserId()).isEqualTo(userId);
                            assertThat(e.getEventType()).isEqualTo(EventType.VIEW_FOLDER_CONTENT);
                        }));
        rootEventRepo.deleteAll();
    }
}
