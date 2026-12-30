package com.techsophy.tsf.commons.acl;

import com.techsophy.tsf.commons.client.AccountClientException;
import org.springframework.http.HttpStatusCode;

import java.io.Serial;

/** An ACL could not be evaluated. Callers must treat this as access denied. */
public class AclEvaluationException extends AccountClientException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception.
     *
     * @param status    HTTP status of the answer, or {@code null} if there was none
     * @param errorCode machine-readable code
     * @param message   text that is safe to log
     * @param cause     the original failure, or {@code null}
     */
    public AclEvaluationException(HttpStatusCode status, String errorCode, String message, Throwable cause) {
        super(status, errorCode, message, cause);
    }
}
