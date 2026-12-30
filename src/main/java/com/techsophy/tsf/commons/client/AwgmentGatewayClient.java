package com.techsophy.tsf.commons.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.techsophy.tsf.commons.internal.BaseUrls;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * The one HTTP client that the account and ACL clients share. Thread-safe.
 *
 * <p>It is built here and not taken from the application's own {@link RestClient} beans, because a client configured
 * for another host would receive the user's bearer token. It never follows redirects, for the same reason.
 */
public final class AwgmentGatewayClient {

    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_DETAIL_LENGTH = 256;
    private static final Pattern BEARER_TOKEN = Pattern.compile("[A-Za-z0-9._~+/-]++=*+");
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private final RestClient restClient;
    private final Duration readTimeout;
    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /**
     * Creates a client.
     *
     * @param gatewayUrl     base URL of the gateway, http or https
     * @param connectTimeout longest wait for a connection
     * @param readTimeout    longest wait for the start of an answer, and then again for the rest of it
     * @throws IllegalArgumentException if the URL is not a plain http(s) URL or a timeout is not positive
     */
    public AwgmentGatewayClient(String gatewayUrl, Duration connectTimeout, Duration readTimeout) {
        String baseUrl = BaseUrls.require(gatewayUrl, "gatewayUrl");
        requirePositive(connectTimeout, "connectTimeout");
        this.readTimeout = requirePositive(readTimeout, "readTimeout");

        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /** Creates the exception for a failed call; matches the constructor of {@link AccountClientException}. */
    @FunctionalInterface
    public interface ErrorFactory {

        /**
         * Creates the exception.
         *
         * @param status    HTTP status, or {@code null} without an answer
         * @param errorCode machine-readable code
         * @param message   text that is safe to log
         * @param cause     the original failure, or {@code null}
         * @return the exception to throw
         */
        AccountClientException create(HttpStatusCode status, String errorCode, String message, Throwable cause);
    }

    /**
     * Sends a GET request.
     *
     * @param path         path below the gateway URL
     * @param bearerToken  token of the caller
     * @param responseType type to read the JSON answer into
     * @param errors       creates the exception for a failed call
     * @param <T>          the response type
     * @return the answer
     * @throws IllegalArgumentException if the token is not a well-formed bearer token
     */
    public <T> T get(String path, String bearerToken, Class<T> responseType, ErrorFactory errors) {
        return send(restClient.get().uri(path), bearerToken, responseType, errors);
    }

    /**
     * Sends a POST request with a JSON body.
     *
     * @param pathTemplate  path below the gateway URL, with one {@code {placeholder}}
     * @param pathVariable  value for the placeholder; it is percent-encoded
     * @param bearerToken   token of the caller
     * @param body          value to send as JSON
     * @param responseType  type to read the JSON answer into
     * @param errors        creates the exception for a failed call
     * @param <T>           the response type
     * @return the answer
     * @throws IllegalArgumentException if the token is not a well-formed bearer token or the body cannot be written
     *                                  as JSON
     */
    public <T> T post(String pathTemplate, String pathVariable, String bearerToken, Map<String, ?> body,
                      Class<T> responseType, ErrorFactory errors) {
        byte[] json;
        try {
            json = objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("The request body cannot be written as JSON", ex);
        }
        return send(restClient.post().uri(pathTemplate, pathVariable)
                .contentType(MediaType.APPLICATION_JSON).body(json), bearerToken, responseType, errors);
    }

    private <T> T send(RestClient.RequestHeadersSpec<?> request, String bearerToken, Class<T> responseType,
                       ErrorFactory errors) {
        // Checked here because the JDK client repeats an illegal header value, and so the token, in its exception.
        if (bearerToken == null || !BEARER_TOKEN.matcher(bearerToken).matches()) {
            throw new IllegalArgumentException("The bearer token is missing or malformed");
        }
        Answer answer;
        try {
            answer = request.headers(headers -> headers.setBearerAuth(bearerToken))
                    .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                    .exchange((httpRequest, response) -> new Answer(response.getStatusCode(), readBody(response)));
        } catch (ResourceAccessException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            throw isTimeout(cause)
                    ? errors.create(null, AccountClientException.TIMEOUT,
                            "The account service did not answer in time", cause)
                    : errors.create(null, AccountClientException.UNREACHABLE,
                            "The account service could not be reached", cause);
        }
        if (!answer.status().is2xxSuccessful()) {
            throw httpError(answer, bearerToken, errors);
        }
        return parse(answer, responseType, errors);
    }

    /** Spring runs two timers with the same limit; which exception arrives depends on the one that fires first. */
    private static boolean isTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof TimeoutException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the body within the read timeout. Spring applies its timeout only until the headers arrive, so without
     * this a stalled body would block the thread for good. Closing the stream is what releases the reader.
     */
    private byte[] readBody(ClientHttpResponse response) throws IOException {
        InputStream body = response.getBody();
        CompletableFuture<Void> deadline = new CompletableFuture<>();
        deadline.orTimeout(readTimeout.toMillis(), TimeUnit.MILLISECONDS)
                .whenCompleteAsync((done, timeout) -> {
                    if (timeout instanceof TimeoutException) {
                        closeQuietly(body);
                    }
                }, Thread::startVirtualThread);
        byte[] content;
        try {
            content = body.readNBytes(MAX_RESPONSE_BYTES + 1);
        } catch (IOException ex) {
            if (deadline.isCompletedExceptionally()) {
                throw bodyTimeout(ex);
            }
            throw ex;
        } finally {
            closeQuietly(body);
        }
        // False means that the deadline won, so the content may be cut short.
        if (!deadline.complete(null)) {
            throw bodyTimeout(null);
        }
        if (content.length > MAX_RESPONSE_BYTES) {
            throw new IOException("The answer is larger than " + MAX_RESPONSE_BYTES + " bytes");
        }
        return content;
    }

    private static HttpTimeoutException bodyTimeout(IOException cause) {
        HttpTimeoutException timeout = new HttpTimeoutException("response body timed out");
        if (cause != null) {
            timeout.initCause(cause);
        }
        return timeout;
    }

    private static void closeQuietly(InputStream body) {
        try {
            body.close();
        } catch (IOException ex) {
            // Nothing to release any more.
        }
    }

    private <T> T parse(Answer answer, Class<T> responseType, ErrorFactory errors) {
        T value;
        try {
            value = objectMapper.readValue(answer.body(), responseType);
        } catch (IOException ex) {
            // The cause is left out because Jackson quotes parts of the body, which may hold personal data.
            throw invalidResponse(answer, errors);
        }
        if (value == null) {
            throw invalidResponse(answer, errors);
        }
        return value;
    }

    private static AccountClientException invalidResponse(Answer answer, ErrorFactory errors) {
        return errors.create(answer.status(), AccountClientException.INVALID_RESPONSE,
                "The account service sent an answer that could not be read", null);
    }

    private AccountClientException httpError(Answer answer, String bearerToken, ErrorFactory errors) {
        JsonNode problem;
        try {
            problem = objectMapper.readTree(answer.body());
        } catch (IOException ex) {
            problem = objectMapper.missingNode(); // for example an HTML page from a proxy
        }
        int status = answer.status().value();
        String reportedCode = problem.path("errorCode").asText();
        String errorCode = ERROR_CODE.matcher(reportedCode).matches() ? reportedCode : "HTTP_" + status;
        String detail = safeText(problem.path("detail").asText(), bearerToken);
        String message = "The account service answered " + status + " " + errorCode
                + (detail.isEmpty() ? "" : ": " + detail);
        return errors.create(answer.status(), errorCode, message, null);
    }

    /** Removes the token and control characters, which could forge log lines, and limits the length. */
    private static String safeText(String text, String bearerToken) {
        String clean = text.replace(bearerToken, "[token]").replaceAll("[\\p{Cntrl}\\u0085\\u2028\\u2029]+", " ").strip();
        return clean.length() > MAX_DETAIL_LENGTH ? clean.substring(0, MAX_DETAIL_LENGTH) : clean;
    }

    private static Duration requirePositive(Duration timeout, String name) {
        Objects.requireNonNull(timeout, name + " must not be null");
        if (timeout.toMillis() <= 0) {
            throw new IllegalArgumentException(name + " must be at least one millisecond");
        }
        return timeout;
    }

    private record Answer(HttpStatusCode status, byte[] body) {
    }
}
