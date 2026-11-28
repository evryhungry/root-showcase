package root.showcase.metadata.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import root.showcase.metadata.dto.MetadataRequestDto;
import root.showcase.metadata.exception.QueueFullException;
import root.showcase.metadata.service.MetadataQueueService;
import root.showcase.metadata.service.MetadataStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/metadata")
@RequiredArgsConstructor
public class MetadataController {
    private final MetadataQueueService queueService;
    private final MetadataStatusService statusService;

    @PostMapping("/request")
    public ResponseEntity<Map<String, String>> enqueueMetadata(@RequestBody MetadataRequestDto req) throws JsonProcessingException {
        return ResponseEntity.ok(queueService.enqueue(req));
    }

    @PostMapping("/status/{requestId}")
    public ResponseEntity<?> getMetadataStatus(@PathVariable String requestId) throws JsonProcessingException {
        return ResponseEntity.ok(statusService.getStatus(requestId));
    }

    /**
     * {@link QueueFullException} 발생 시 503 + {@code {"error":"queue_full"}} 응답으로 변환한다.
     *
     * @param ex enqueue 단계에서 LLEN 가드가 던진 예외
     * @return 503 Service Unavailable + 고정 에러 바디
     */
    @ExceptionHandler(QueueFullException.class)
    public ResponseEntity<Map<String, String>> handleQueueFull(QueueFullException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "queue_full"));
    }
}
