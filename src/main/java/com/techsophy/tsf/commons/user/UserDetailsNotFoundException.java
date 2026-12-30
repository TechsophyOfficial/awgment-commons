package com.techsophy.tsf.commons.user;

import com.techsophy.tsf.commons.client.AccountClientException;
import org.springframework.http.HttpStatusCode;

import java.io.Serial;

/** The account service has no profile for the current user. */
public class UserDetailsNotFoundException extends AccountClientException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception.
     *
     * @param status    HTTP status of the answer
     * @param errorCode machine-readable code
     * @param message   text that is safe to log
     * @param cause     the original failure, or {@code null}
     */
    public UserDetailsNotFoundException(HttpStatusCode status, String errorCode, String message, Throwable cause) {
        super(status, errorCode, message, cause);
    }
}
