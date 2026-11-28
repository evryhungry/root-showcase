package root.showcase.metadata.event;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetadataEventLoggerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MetadataEventLogger eventLogger;
    private Logger eventLog;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        eventLogger = new MetadataEventLogger(objectMapper);
        eventLog = (Logger) LoggerFactory.getLogger("root.showcase.metadata.event");
        appender = new ListAppender<>();
        appender.start();
        eventLog.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        eventLog.detachAppender(appender);
    }

    private JsonNode lastLine() throws Exception {
        assertFalse(appender.list.isEmpty(), "이벤트 로그 라인이 출력되지 않았다");
        String line = appender.list.get(appender.list.size() - 1).getFormattedMessage();
        return objectMapper.readTree(line); // 라인이 유효 JSON 인지 검증 겸용
    }

    @Test
    void recordResult_writesValidMetadataResultEvent() throws Exception {
        eventLogger.recordResult("req-1", "linkedin.com",
                MetadataEventLogger.Result.success, Duration.ofMillis(1234), null);

        JsonNode json = lastLine();
        assertEquals("metadata_result", json.get("event").asText());
        assertTrue(json.hasNonNull("ts"));
        assertEquals("req-1", json.get("requestId").asText());
        assertEquals("linkedin.com", json.get("host").asText());
        assertEquals("success", json.get("result").asText());
        assertEquals(1234, json.get("duration_ms").asLong());
        assertFalse(json.has("reason"), "성공 이벤트에는 reason 필드가 없어야 한다");
    }

    @Test
    void recordResult_includesReason_whenFailed() throws Exception {
        eventLogger.recordResult("req-2", "instagram.com",
                MetadataEventLogger.Result.failed, Duration.ofMillis(50), "timeout");

        JsonNode json = lastLine();
        assertEquals("failed", json.get("result").asText());
        assertEquals("timeout", json.get("reason").asText());
        assertFalse(json.get("reason").asText().contains("/"),
                "reason 에는 URL path/query 가 포함되면 안 된다 (host 분류 문자열만)");
    }

    @Test
    void recordFinalResult_keepsDurationAndAddsSegmentTimings() throws Exception {
        eventLogger.recordFinalResult("req-3", "instagram.com",
                MetadataEventLogger.Result.success, new JobTiming(3000L, 2000L, 5000L, 2), null);

        JsonNode json = lastLine();
        assertEquals("metadata_result", json.get("event").asText());
        assertEquals("success", json.get("result").asText());
        assertEquals(2000, json.get("duration_ms").asLong(), "기존 duration_ms 는 처리 시간으로 유지돼야 한다");
        assertEquals(2000, json.get("processing_ms").asLong());
        assertEquals(3000, json.get("queue_wait_ms").asLong());
        assertEquals(5000, json.get("total_ms").asLong());
        assertEquals(2, json.get("attempts").asInt());
    }

    @Test
    void recordFinalResult_omitsQueueWaitAndTotal_whenUnmeasured() throws Exception {
        eventLogger.recordFinalResult("req-4", "threads.net",
                MetadataEventLogger.Result.failed, new JobTiming(null, 700L, null, 3), "timeout");

        JsonNode json = lastLine();
        assertEquals("failed", json.get("result").asText());
        assertEquals("timeout", json.get("reason").asText());
        assertEquals(700, json.get("duration_ms").asLong());
        assertEquals(700, json.get("processing_ms").asLong());
        assertEquals(3, json.get("attempts").asInt());
        assertFalse(json.has("queue_wait_ms"), "측정 불가 값은 필드 자체가 없어야 한다");
        assertFalse(json.has("total_ms"), "측정 불가 값은 필드 자체가 없어야 한다");
    }

    @Test
    void recordResult_retryEvent_hasNoSegmentFields() throws Exception {
        eventLogger.recordResult("req-5", "linkedin.com",
                MetadataEventLogger.Result.retry, Duration.ofMillis(300), "timeout");

        JsonNode json = lastLine();
        assertEquals("retry", json.get("result").asText());
        assertEquals(300, json.get("duration_ms").asLong());
        assertFalse(json.has("processing_ms"));
        assertFalse(json.has("queue_wait_ms"));
        assertFalse(json.has("total_ms"));
        assertFalse(json.has("attempts"));
    }

    @Test
    void recordQueueLength_writesValidQueueLengthEvent() throws Exception {
        eventLogger.recordQueueLength(42);

        JsonNode json = lastLine();
        assertEquals("metadata_queue_length", json.get("event").asText());
        assertTrue(json.hasNonNull("ts"));
        assertEquals(42, json.get("length").asLong());
    }

    @Test
    void recordRedisMemory_writesValidRedisMemoryEvent() throws Exception {
        eventLogger.recordRedisMemory(256, 1024);

        JsonNode json = lastLine();
        assertEquals("redis_memory", json.get("event").asText());
        assertTrue(json.hasNonNull("ts"));
        assertEquals(256, json.get("used_bytes").asLong());
        assertEquals(1024, json.get("max_bytes").asLong());
        assertEquals(0.25, json.get("ratio").asDouble(), 0.0001);
    }

    @Test
    void recordRedisMemory_ratioZero_whenMaxBytesUnset() throws Exception {
        eventLogger.recordRedisMemory(256, 0);

        JsonNode json = lastLine();
        assertEquals(0.0, json.get("ratio").asDouble(), 0.0001);
    }


    @Test
    void recordInvalidInput_shouldWriteInputSampleAndLength() throws Exception {
        eventLogger.recordInvalidInput("req-9", "instagram://share?***", 42);

        JsonNode json = lastLine();
        assertEquals("metadata_invalid_input", json.get("event").asText());
        assertTrue(json.hasNonNull("ts"));
        assertEquals("req-9", json.get("requestId").asText());
        assertEquals("instagram://share?***", json.get("input").asText());
        assertEquals(42, json.get("input_length").asInt());
    }
}
