package root.showcase.metadata.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PermanentMetadataExceptionTest {

    @Test
    void carriesReasonAndMessage() {
        PermanentMetadataException ex =
                new PermanentMetadataException("blocked_host", "blocked host: linkedin.com");

        assertThat(ex.getReason()).isEqualTo("blocked_host");
        assertThat(ex.getMessage()).isEqualTo("blocked host: linkedin.com");
    }

    @Test
    void isRuntimeException() {
        assertThat(new PermanentMetadataException("invalid_url", "bad url"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void preservesCauseWhenProvided() {
        IllegalArgumentException cause = new IllegalArgumentException("inner");
        PermanentMetadataException ex =
                new PermanentMetadataException("invalid_url", "bad url", cause);

        assertThat(ex.getCause()).isSameAs(cause);
        assertThat(ex.getReason()).isEqualTo("invalid_url");
    }
}
