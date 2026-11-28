package root.showcase.metadata.exception;

public class TransientMetadataException extends RuntimeException {

    private final String reason;

    public TransientMetadataException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    public TransientMetadataException(String reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }
}
