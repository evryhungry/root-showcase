package root.showcase.statistic.service;

import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.entity.RootEvent;
import root.showcase.statistic.repo.RootEventRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.*;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RootEventWriterTest {

    @InjectMocks
    private RootEventWriter rootEventWriter;

    @Mock
    private RootEventRepo rootEventRepo;

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void write_savesEventWithGivenOccurredAt() {
        UUID userId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-10-02T09:00:00Z");

        rootEventWriter.write(userId, EventType.CREATE_FOLDER, occurredAt);

        ArgumentCaptor<RootEvent> captor = ArgumentCaptor.forClass(RootEvent.class);
        verify(rootEventRepo).save(captor.capture());
        RootEvent saved = captor.getValue();
        assertEquals(userId, saved.getUserId());
        assertEquals(EventType.CREATE_FOLDER, saved.getEventType());
        assertEquals(occurredAt, saved.getTimestamp());
    }

    @Test
    void write_nonDedupedType_doesNotTouchRedis() {
        rootEventWriter.write(UUID.randomUUID(), EventType.SHOW_HOME, Instant.now());

        verifyNoInteractions(redisTemplate);
        verify(rootEventRepo).save(any(RootEvent.class));
    }

    @Test
    void write_firstSearchInWindow_savesAndSetsDedupeKeyFor30Seconds() {
        UUID userId = UUID.randomUUID();
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        rootEventWriter.write(userId, EventType.SEARCH, Instant.now());

        verify(valueOps).setIfAbsent(eq("event:dedupe:SEARCH:" + userId), anyString(), eq(Duration.ofSeconds(30)));
        verify(rootEventRepo).save(any(RootEvent.class));
    }

    @Test
    void write_repeatedSearchWithinWindow_isSkipped() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        rootEventWriter.write(UUID.randomUUID(), EventType.SEARCH, Instant.now());

        verify(rootEventRepo, never()).save(any());
    }

    @Test
    void write_firstAppAccessInWindow_savesAndSetsDedupeKeyFor30Seconds() {
        UUID userId = UUID.randomUUID();
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        rootEventWriter.write(userId, EventType.APP_ACCESS, Instant.now());

        verify(valueOps).setIfAbsent(eq("event:dedupe:APP_ACCESS:" + userId), anyString(), eq(Duration.ofSeconds(30)));
        verify(rootEventRepo).save(any(RootEvent.class));
    }

    @Test
    void write_repeatedAppAccessWithinWindow_isSkipped() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        rootEventWriter.write(UUID.randomUUID(), EventType.APP_ACCESS, Instant.now());

        verify(rootEventRepo, never()).save(any());
    }

    @Test
    void write_whenRedisFails_stillSavesEvent() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        rootEventWriter.write(UUID.randomUUID(), EventType.SEARCH, Instant.now());

        verify(rootEventRepo).save(any(RootEvent.class));
    }

    @Test
    void write_withoutUserId_skipsDedupeAndSaves() {
        rootEventWriter.write(null, EventType.SEARCH, Instant.now());

        verifyNoInteractions(redisTemplate);
        verify(rootEventRepo).save(any(RootEvent.class));
    }
}
