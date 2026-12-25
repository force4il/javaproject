package src.client;

/** Транспортная ошибка не означает, что сервер не успел выполнить запрос. */
public final class ApiException extends RuntimeException {
    public enum Kind { CONNECTION, TIMEOUT, INTERRUPTED, NETWORK, HTTP, RESPONSE, REQUEST }

    private final Kind kind;
    private final int status;
    private final String code;

    ApiException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.status = 0;
        this.code = "";
    }

    ApiException(int status, String code, String message) {
        super("HTTP " + status + " — " + message);
        this.kind = Kind.HTTP;
        this.status = status;
        this.code = code;
    }

    public Kind kind() { return kind; }
    public int status() { return status; }
    public String code() { return code; }
}
