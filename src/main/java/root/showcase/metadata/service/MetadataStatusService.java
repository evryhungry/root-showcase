package root.showcase.metadata.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.dto.MetadataResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MetadataStatusService {
    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;

    /**
     * requestId에 해당하는 메타데이터 처리 상태를 반환한다.
     *
     * <p>결과 JSON에 {@code status} 필드가 있으면 그 값을 그대로 반환하고(신규 failed 스키마),
     * 없으면 기존 {@code done} 응답으로 wrap 해 하위 호환을 유지한다.
     *
     * @param requestId 조회할 요청 식별자
     * @return pending / done / failed 상태 맵 (done이면 {@code data}, failed면 {@code reason} 포함 가능)
     * @throws JsonProcessingException 저장된 결과 JSON 파싱에 실패한 경우
     */
    public Map<String, Object> getStatus(String requestId) throws JsonProcessingException {
        String resultJson = redisTemplate.opsForValue().get("metadata_result:" + requestId);
        if (resultJson == null) {
            return Map.of("status", "pending");
        }

        JsonNode node = objectMapper.readTree(resultJson);
        if (node.hasNonNull("status")) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("status", node.get("status").asText());
            if (node.hasNonNull("reason")) {
                response.put("reason", node.get("reason").asText());
            }
            return response;
        }

        MetadataResponseDto result = objectMapper.treeToValue(node, MetadataResponseDto.class);
        return Map.of("status", "done", "data", result);
    }
}
