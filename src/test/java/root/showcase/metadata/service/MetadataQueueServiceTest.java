package root.showcase.metadata.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.config.MetadataWorkerProperties;
import root.showcase.metadata.dto.MetadataRequestDto;
import root.showcase.metadata.exception.QueueFullException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.ArgumentCaptor;
import org.mockito.Spy;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetadataQueueServiceTest {

    private static final String QUEUE_KEY = "metadata:queue";
    private static final Instant NOW = Instant.parse("2026-10-06T09:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ListOperations<String, String> listOperations;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lenient().when(redisTemplate.opsForList()).thenReturn(listOperations);
    }

    private MetadataQueueService buildService(int maxQueueSize) {
        return new MetadataQueueService(redisTemplate, objectMapper, props(maxQueueSize), FIXED_CLOCK);
    }

    private MetadataWorkerProperties props(int maxQueueSize) {
        return new MetadataWorkerProperties(
                10, 1000L, 2, maxQueueSize,
                new MetadataWorkerProperties.Pool(4, 16, 1000, "meta-async-"));
    }

    private MetadataRequestDto request() {
        MetadataRequestDto dto = new MetadataRequestDto();
        dto.setUrl("https://example.com");
        return dto;
    }

    @Test
    void enqueue_queueBelowLimit_pushesAndReturnsRequestId() throws JsonProcessingException {
        MetadataQueueService service = buildService(100);
        when(listOperations.size(QUEUE_KEY)).thenReturn(99L);

        Map<String, String> result = service.enqueue(request());

        assertThat(result.get("requestId")).isNotBlank();
        verify(listOperations).leftPush(eq(QUEUE_KEY), anyString());
    }

    @Test
    void enqueue_queueAtLimit_throwsQueueFullExceptionAndDoesNotPush() {
        MetadataQueueService service = buildService(100);
        when(listOperations.size(QUEUE_KEY)).thenReturn(100L);

        assertThatThrownBy(() -> service.enqueue(request()))
                .isInstanceOf(QueueFullException.class);

        verify(listOperations, never()).leftPush(anyString(), anyString());
    }

    @Test
    void enqueue_queueAboveLimit_throwsQueueFullExceptionAndDoesNotPush() {
        MetadataQueueService service = buildService(100);
        when(listOperations.size(QUEUE_KEY)).thenReturn(150L);

        assertThatThrownBy(() -> service.enqueue(request()))
                .isInstanceOf(QueueFullException.class);

        verify(listOperations, never()).leftPush(anyString(), anyString());
    }

    @Test
    void enqueue_nullLlenTreatedAsEmpty_pushesNormally() throws JsonProcessingException {
        MetadataQueueService service = buildService(100);
        when(listOperations.size(QUEUE_KEY)).thenReturn(null);

        Map<String, String> result = service.enqueue(request());

        assertThat(result.get("requestId")).isNotBlank();
        verify(listOperations).leftPush(eq(QUEUE_KEY), anyString());
    }

    @Test
    void enqueue_emptyQueue_pushesNormally() throws JsonProcessingException {
        MetadataQueueService service = buildService(10000);
        when(listOperations.size(QUEUE_KEY)).thenReturn(0L);

        Map<String, String> result = service.enqueue(request());

        assertThat(result.get("requestId")).isNotBlank();
        verify(listOperations).leftPush(eq(QUEUE_KEY), anyString());
    }

    @Test
    void enqueue_recordsEnqueuedAtAndKeepsExistingFields() throws JsonProcessingException {
        MetadataQueueService service = buildService(100);
        when(listOperations.size(QUEUE_KEY)).thenReturn(0L);

        Map<String, String> result = service.enqueue(request());

        ArgumentCaptor<String> pushed = ArgumentCaptor.forClass(String.class);
        verify(listOperations).leftPush(eq(QUEUE_KEY), pushed.capture());
        Map<?, ?> job = objectMapper.readValue(pushed.getValue(), Map.class);
        assertThat(job.get("enqueuedAt")).isEqualTo(String.valueOf(NOW.toEpochMilli()));
        assertThat(job.get("requestId")).isEqualTo(result.get("requestId"));
        assertThat(job.get("url")).isEqualTo("https://example.com");
    }
}
