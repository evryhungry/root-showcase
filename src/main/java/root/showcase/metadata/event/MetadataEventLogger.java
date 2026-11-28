package root.showcase.metadata.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class MetadataEventLogger {

    public enum Result {
        success, failed, retry
    }

    private static final Logger EVENT_LOG = LoggerFactory.getLogger("root.showcase.metadata.event");

    private final ObjectMapper objectMapper;

    /**
     * 메타데이터 처리 1건의 결과를 구조화 JSON 이벤트 로그로 기록한다.
     *
     * @param requestId 요청 식별자
     * @param host      정규화된 호스트
     * @param result    처리 결과 (success/failed/retry)
     * @param duration  처리 소요 시간 (null이면 0ms)
     * @param reason    실패/재시도 분류 사유 (성공이거나 사유가 없으면 null)
     */
    public void recordResult(String requestId, String host, Result result, Duration duration, String reason) {
        Map<String, Object> event = baseEvent("metadata_result");
        event.put("requestId", requestId);
        event.put("host", host);
        event.put("result", result.name());
        event.put("duration_ms", duration == null ? 0L : duration.toMillis());
        if (reason != null && !reason.isBlank()) {
            event.put("reason", reason);
        }
        write(event);
    }

    /**
     * 메타데이터 작업 1건의 최종 결과(success/failed)를 구간별 지연 시간과 함께 기록한다.
     * {@code duration_ms}는 기존 집계와의 호환을 위해 처리 시간으로 유지하고, 측정 불가한 구간은 필드를 생략한다.
     *
     * @param requestId 요청 식별자
     * @param host      정규화된 호스트
     * @param result    최종 결과 (success/failed)
     * @param timing    구간별 지연 시간과 시도 횟수
     * @param reason    실패 분류 사유 (성공이거나 사유가 없으면 null)
     */
    public void recordFinalResult(String requestId, String host, Result result, JobTiming timing, String reason) {
        Map<String, Object> event = baseEvent("metadata_result");
        event.put("requestId", requestId);
        event.put("host", host);
        event.put("result", result.name());
        event.put("duration_ms", timing.processingMs());
        if (reason != null && !reason.isBlank()) {
            event.put("reason", reason);
        }
        event.put("processing_ms", timing.processingMs());
        if (timing.queueWaitMs() != null) {
            event.put("queue_wait_ms", timing.queueWaitMs());
        }
        if (timing.totalMs() != null) {
            event.put("total_ms", timing.totalMs());
        }
        event.put("attempts", timing.attempts());
        write(event);
    }

    /**
     * URL을 추출하지 못한(invalid_url) 입력을 원인 분석용 이벤트 로그로 기록한다.
     *
     * @param requestId   요청 식별자
     * @param inputSample 민감한 부분을 가리고 길이를 제한한 입력 ({@code MetadataUrls.inputSample})
     * @param inputLength 원본 입력 길이
     */
    public void recordInvalidInput(String requestId, String inputSample, int inputLength) {
        Map<String, Object> event = baseEvent("metadata_invalid_input");
        event.put("requestId", requestId);
        event.put("input", inputSample);
        event.put("input_length", inputLength);
        write(event);
    }

    /**
     * 현재 metadata:queue 길이를 이벤트 로그로 기록한다.
     *
     * @param length 큐 길이
     */
    public void recordQueueLength(long length) {
        Map<String, Object> event = baseEvent("metadata_queue_length");
        event.put("length", length);
        write(event);
    }

    /**
     * Redis 메모리 사용량을 이벤트 로그로 기록한다.
     *
     * @param usedBytes 현재 사용 메모리(bytes)
     * @param maxBytes  maxmemory 설정값(bytes), 미설정 시 0
     */
    public void recordRedisMemory(long usedBytes, long maxBytes) {
        Map<String, Object> event = baseEvent("redis_memory");
        event.put("used_bytes", usedBytes);
        event.put("max_bytes", maxBytes);
        event.put("ratio", maxBytes > 0 ? (double) usedBytes / maxBytes : 0.0);
        write(event);
    }

    private Map<String, Object> baseEvent(String eventName) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", eventName);
        event.put("ts", Instant.now().toString());
        return event;
    }

    private void write(Map<String, Object> event) {
        try {
            EVENT_LOG.info(objectMapper.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            log.warn("metadata 이벤트 직렬화 실패 - event={}", event.get("event"), e);
        }
    }
}
