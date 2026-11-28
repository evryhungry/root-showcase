package root.showcase.statistic.repo;

import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.entity.RootEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class RootEventRepoTest {

    @Autowired
    private RootEventRepo rootEventRepo;

    @Autowired
    private TestEntityManager em;

    @Test
    void save_persistsUuidEnumAndInstantRoundTrip() {
        UUID userId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-10-01T12:34:56.123456Z");
        RootEvent saved = rootEventRepo.save(RootEvent.builder()
                .userId(userId)
                .eventType(EventType.CREATE_FOLDER)
                .timestamp(occurredAt)
                .build());
        em.flush();
        em.clear();

        RootEvent found = rootEventRepo.findById(saved.getId()).orElseThrow();
        assertThat(found.getUserId()).isEqualTo(userId);
        assertThat(found.getEventType()).isEqualTo(EventType.CREATE_FOLDER);
        assertThat(found.getTimestamp()).isEqualTo(occurredAt);
    }
}
