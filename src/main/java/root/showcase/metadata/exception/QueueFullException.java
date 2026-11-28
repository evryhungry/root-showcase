package root.showcase.metadata.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class QueueFullException extends RuntimeException {

    public QueueFullException() {
        super("queue_full");
    }

    public QueueFullException(String message) {
        super(message);
    }
}
