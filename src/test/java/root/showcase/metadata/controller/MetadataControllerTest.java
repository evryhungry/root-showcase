package root.showcase.metadata.controller;

import root.showcase.metadata.exception.QueueFullException;
import root.showcase.metadata.service.MetadataQueueService;
import root.showcase.metadata.service.MetadataStatusService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataControllerTest {

    private final MetadataController controller = new MetadataController(
            Mockito.mock(MetadataQueueService.class),
            Mockito.mock(MetadataStatusService.class));

    @Test
    void handleQueueFull_returns503WithQueueFullErrorBody() {
        ResponseEntity<Map<String, String>> response =
                controller.handleQueueFull(new QueueFullException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).containsEntry("error", "queue_full");
    }

    @Test
    void handleQueueFull_isUnaffectedByCustomExceptionMessage() {
        ResponseEntity<Map<String, String>> response =
                controller.handleQueueFull(new QueueFullException("metadata:queue exceeded 10000"));

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).containsEntry("error", "queue_full");
    }
}
