package root.showcase.metadata.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import static org.assertj.core.api.Assertions.assertThat;

class QueueFullExceptionTest {

    @Test
    void isRuntimeException() {
        assertThat(new QueueFullException()).isInstanceOf(RuntimeException.class);
    }

    @Test
    void carriesDefaultMessage() {
        assertThat(new QueueFullException().getMessage()).isEqualTo("queue_full");
    }

    @Test
    void allowsCustomMessage() {
        assertThat(new QueueFullException("metadata:queue exceeded 10000").getMessage())
                .isEqualTo("metadata:queue exceeded 10000");
    }

    @Test
    void isAnnotatedWithServiceUnavailableResponseStatus() {
        ResponseStatus rs = QueueFullException.class.getAnnotation(ResponseStatus.class);
        assertThat(rs).as("@ResponseStatus must be present").isNotNull();
        assertThat(rs.value()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
