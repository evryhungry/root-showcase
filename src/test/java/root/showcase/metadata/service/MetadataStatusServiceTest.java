package root.showcase.metadata.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.dto.MetadataResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

class MetadataStatusServiceTest {

    @InjectMocks
    private MetadataStatusService metadataStatusService;

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void getStatus_returnsPending_whenKeyAbsent() throws JsonProcessingException {
        String requestId = "test-request-id";
        when(valueOperations.get("metadata_result:" + requestId)).thenReturn(null);

        Map<String, Object> result = metadataStatusService.getStatus(requestId);

        assertEquals("pending", result.get("status"));
    }

    @Test
    void getStatus_returnsDone_whenLegacyValueWithoutStatusField() throws JsonProcessingException {
        String requestId = "test-request-id";
        String legacyJson = "{\"linkedUrl\":\"https://example.com\",\"title\":\"Example\","
                + "\"thumbnail\":\"thumb.jpg\",\"siteName\":\"Example Site\"}";

        when(valueOperations.get("metadata_result:" + requestId)).thenReturn(legacyJson);

        Map<String, Object> result = metadataStatusService.getStatus(requestId);

        assertEquals("done", result.get("status"));
        assertNotNull(result.get("data"));
        assertInstanceOf(MetadataResponseDto.class, result.get("data"));
    }

    @Test
    void getStatus_returnsFailed_whenJsonHasStatusFailed() throws JsonProcessingException {
        String requestId = "test-request-id";
        String failedJson = "{\"status\":\"failed\",\"host\":\"linkedin.com\"}";

        when(valueOperations.get("metadata_result:" + requestId)).thenReturn(failedJson);

        Map<String, Object> result = metadataStatusService.getStatus(requestId);

        assertEquals("failed", result.get("status"));
    }

    @Test
    void getStatus_returnsFailedWithReason_whenJsonHasStatusFailedAndReason() throws JsonProcessingException {
        String requestId = "test-request-id";
        String failedJson = "{\"status\":\"failed\",\"reason\":\"timeout\",\"host\":\"linkedin.com\"}";

        when(valueOperations.get("metadata_result:" + requestId)).thenReturn(failedJson);

        Map<String, Object> result = metadataStatusService.getStatus(requestId);

        assertEquals("failed", result.get("status"));
        assertEquals("timeout", result.get("reason"));
    }

    @Test
    void getStatus_shouldReturnDone_whenFallbackResultWithNullThumbnail() throws JsonProcessingException {
        String requestId = "fallback-id";
        String fallbackJson = "{\"linkedUrl\":\"https://naver.me/abc\",\"title\":\"naver.me\","
                + "\"thumbnail\":null,\"siteName\":null}";
        when(valueOperations.get("metadata_result:" + requestId)).thenReturn(fallbackJson);

        Map<String, Object> result = metadataStatusService.getStatus(requestId);

        assertEquals("done", result.get("status"));
        MetadataResponseDto data = assertInstanceOf(MetadataResponseDto.class, result.get("data"));
        assertEquals("https://naver.me/abc", data.getLinkedUrl());
        assertEquals("naver.me", data.getTitle());
        assertEquals(null, data.getThumbnail());
    }
}
