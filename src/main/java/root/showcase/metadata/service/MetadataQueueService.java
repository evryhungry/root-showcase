package root.showcase.metadata.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.config.MetadataWorkerProperties;
import root.showcase.metadata.dto.MetadataRequestDto;
import root.showcase.metadata.exception.QueueFullException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MetadataQueueService {

    private static final String QUEUE_KEY = "metadata:queue";

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;
    private final MetadataWorkerProperties properties;
    private final Clock clock;

    /**
     * 메타데이터 작업을 Redis 리스트({@code metadata:queue})에 enqueue 한다.
     *
     * <p>enqueue 직전에 {@code LLEN} 으로 큐 길이를 확인하고 {@code max-queue-size} 이상이면
     * {@link QueueFullException} 을 던져 컨트롤러가 503 으로 응답하게 한다. LLEN 검사
     * 와 push 사이의 race 는 허용 — 소량의 초과(5~10건)는 운영적 영향이 미미하다.
     * 큐 대기 시간 측정을 위해 job 에 enqueue 시각({@code enqueuedAt}, epoch ms 문자열)을 함께 저장한다.
     *
     * @param req 요청 DTO (현재는 url 만 사용)
     * @return {@code {requestId: <uuid>}}
     * @throws QueueFullException 큐가 한도에 도달했을 때
     * @throws JsonProcessingException job JSON 직렬화 실패 시
     */
    public Map<String, String> enqueue(MetadataRequestDto req) throws JsonProcessingException {
        Long currentLength = redisTemplate.opsForList().size(QUEUE_KEY);
        long length = currentLength == null ? 0L : currentLength;
        if (length >= properties.maxQueueSize()) {
            throw new QueueFullException(
                    "metadata:queue exceeded " + properties.maxQueueSize() + " (current=" + length + ")");
        }

        String requestId = UUID.randomUUID().toString();
        Map<String, String> job = Map.of(
                "requestId", requestId,
                "url", req.getUrl(),
                "enqueuedAt", String.valueOf(clock.millis()));
        redisTemplate.opsForList().leftPush(QUEUE_KEY, objectMapper.writeValueAsString(job));
        return Map.of("requestId", requestId);
    }
}
