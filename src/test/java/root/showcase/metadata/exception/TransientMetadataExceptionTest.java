package root.showcase.metadata.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransientMetadataExceptionTest {

    @Test
    void carriesReasonAndMessage() {
        TransientMetadataException ex =
                new TransientMetadataException("timeout", "request timed out");

        assertThat(ex.getReason()).isEqualTo("timeout");
        assertThat(ex.getMessage()).isEqualTo("request timed out");
    }

    @Test
    void isRuntimeException() {
        assertThat(new TransientMetadataException("http_5xx", "upstream 502"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void preservesCauseWhenProvided() {
        RuntimeException cause = new RuntimeException("inner");
        TransientMetadataException ex =
                new TransientMetadataException("empty_html", "empty body", cause);

        assertThat(ex.getCause()).isSameAs(cause);
        assertThat(ex.getReason()).isEqualTo("empty_html");
    }
}
