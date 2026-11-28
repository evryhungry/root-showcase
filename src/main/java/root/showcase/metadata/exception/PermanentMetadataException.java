package root.showcase.metadata.exception;

public class PermanentMetadataException extends RuntimeException {

    private final String reason;

    public PermanentMetadataException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    public PermanentMetadataException(String reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }
}
