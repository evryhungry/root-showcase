package root.showcase.statistic.service;

import root.showcase.statistic.constants.EventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.*;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

class RootEventServiceTest {

    @InjectMocks
    private RootEventService rootEventService;

    @Mock
    private RootEventWriter rootEventWriter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void record_capturesOccurredAtAtCallTimeAndDelegatesToWriter() {
        UUID userId = UUID.randomUUID();
        Instant before = Instant.now();

        rootEventService.record(userId, EventType.CREATE_FOLDER);

        Instant after = Instant.now();
        ArgumentCaptor<Instant> occurredAt = ArgumentCaptor.forClass(Instant.class);
        verify(rootEventWriter).write(eq(userId), eq(EventType.CREATE_FOLDER), occurredAt.capture());
        assertThat(occurredAt.getValue()).isBetween(before, after);
    }
}
