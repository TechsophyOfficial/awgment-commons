package com.techsophy.tsf.commons.client;

import org.springframework.http.HttpStatusCode;

import java.io.Serial;
import java.util.Optional;

/**
 * A call to the account service failed.
 *
 * <p>The message holds only the status, the error code and the cleaned-up {@code detail} of the problem document. It
 * never holds the bearer token or the raw response body.
 */
public class AccountClientException extends RuntimeException {

    /** Error code: no connection, or the connection broke. */
    public static final String UNREACHABLE = "ACCOUNT_SERVICE_UNREACHABLE";
    /** Error code: the service did not answer in time. */
    public static final String TIMEOUT = "ACCOUNT_SERVICE_TIMEOUT";
    /** Error code: the service reported success, but its answer could not be read. */
    public static final String INVALID_RESPONSE = "INVALID_ACCOUNT_SERVICE_RESPONSE";

    @Serial
    private static final long serialVersionUID = 1L;

    /** HTTP status of the answer; {@code null} if there was none. */
    private final HttpStatusCode status;
    /** Machine-readable code. */
    private final String errorCode;

    /**
     * Creates an exception.
     *
     * @param status    HTTP status of the answer, or {@code null} if there was none
     * @param errorCode machine-readable code
     * @param message   text that is safe to log
     * @param cause     the original failure, or {@code null}
     */
    public AccountClientException(HttpStatusCode status, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.errorCode = errorCode;
    }

    /**
     * Returns the HTTP status that the service answered with.
     *
     * @return the status, or empty when there was no answer
     */
    public Optional<HttpStatusCode> getStatus() {
        return Optional.ofNullable(status);
    }

    /**
     * Returns the {@code errorCode} of the problem document, {@code HTTP_<status>} if the answer had none, or one of
     * the constants of this class.
     *
     * @return the code, never {@code null}
     */
    public String getErrorCode() {
        return errorCode;
    }
}
