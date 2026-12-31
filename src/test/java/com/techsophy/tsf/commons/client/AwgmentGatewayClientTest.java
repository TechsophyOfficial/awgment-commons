package com.techsophy.tsf.commons.client;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@WireMockTest
@Timeout(20)
class AwgmentGatewayClientTest {

    private static final String TOKEN = "header.payload.signature";
    private static final Duration LONG = Duration.ofSeconds(10);
    private static final Duration SHORT = Duration.ofMillis(300);

    private String baseUrl;
    private AwgmentGatewayClient client;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wireMock) {
        baseUrl = wireMock.getHttpBaseUrl();
        client = new AwgmentGatewayClient(baseUrl, LONG, LONG);
    }

    @Test
    void sendsTokenAndAcceptHeader() {
        stubFor(any(anyUrl()).willReturn(okJson("{\"a\":1}")));

        assertThat(get(client)).containsEntry("a", 1);

        verify(getRequestedFor(urlEqualTo("/x"))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN))
                .withHeader("Accept", equalTo("application/json, application/problem+json")));
    }

    @Test
    void keepsTheGatewayPathAndEncodesThePathVariable() {
        stubFor(any(anyUrl()).willReturn(okJson("{}")));
        var withPath = new AwgmentGatewayClient(baseUrl + "/api/", LONG, LONG);

        withPath.post("/v/{id}/run", "a/../b?c#d", TOKEN, Map.of("k", "v"), Map.class, AccountClientException::new);

        verify(postRequestedFor(urlEqualTo("/api/v/a%2F..%2Fb%3Fc%23d/run"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("{\"k\":\"v\"}")));
    }

    @ParameterizedTest
    @CsvSource({"400, UNTRUSTED_ACL_CONTEXT", "401, UNAUTHORIZED", "403, ACCESS_DENIED", "404, USER_NOT_FOUND",
            "500, INTERNAL_ERROR", "503, UNAVAILABLE"})
    void mapsProblemDocumentsOfGetAndPost(int status, String code) {
        stubFor(any(anyUrl()).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"errorCode\":\"" + code + "\",\"detail\":\"Something went wrong.\"}")));

        for (var error : new AccountClientException[] {getError(client), postError(client)}) {
            assertThat(error.getStatus()).hasValueSatisfying(s -> assertThat(s.value()).isEqualTo(status));
            assertThat(error.getErrorCode()).isEqualTo(code);
            assertThat(error).hasMessage(
                    "The account service answered " + status + " " + code + ": Something went wrong.");
        }
    }

    @Test
    void errorTextIsCleanedAndNeverHoldsTheToken() {
        stubFor(any(anyUrl()).willReturn(aResponse().withStatus(400).withBody("{\"errorCode\":\"bad\\ncode\","
                + "\"detail\":\"line1\\r\\nFORGED \\u2028" + TOKEN + " " + "x".repeat(500) + "\"}")));

        var error = getError(client);

        assertThat(error.getErrorCode()).isEqualTo("HTTP_400");
        assertThat(error.getMessage()).contains("line1 FORGED").hasSizeLessThan(400)
                .doesNotContain("\n", "\r", "\u2028");
        assertThat(stackTraceOf(error)).doesNotContain(TOKEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<html>secret page</html>", "[]", "null", "\"text\""})
    void errorsWithoutProblemDocumentUseTheStatus(String body) {
        stubFor(any(anyUrl()).willReturn(aResponse().withStatus(502).withBody(body)));

        var error = getError(client);

        assertThat(error.getErrorCode()).isEqualTo("HTTP_502");
        assertThat(error).hasMessage("The account service answered 502 HTTP_502");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{\"email\":\"jane@example.com\"", "[\"jane@example.com\"]"})
    void unreadableSuccessIsAnErrorThatDoesNotQuoteTheBody(String body) {
        stubFor(any(anyUrl()).willReturn(okJson(body)));

        var error = getError(client);

        assertThat(error.getErrorCode()).isEqualTo(AccountClientException.INVALID_RESPONSE);
        assertThat(stackTraceOf(error)).doesNotContain("jane@example.com");
    }

    @Test
    void oversizedAnswerIsRejected() {
        stubFor(any(anyUrl()).willReturn(okJson("{\"a\":\"" + "x".repeat(1024 * 1024) + "\"}")));

        var error = getError(client);

        assertThat(error.getErrorCode()).isEqualTo(AccountClientException.UNREACHABLE);
        assertThat(error.getCause()).hasMessageContaining("larger than");
    }

    @Test
    void redirectsAreNotFollowed() {
        stubFor(any(urlEqualTo("/x")).willReturn(
                aResponse().withStatus(302).withHeader("Location", baseUrl + "/elsewhere")));

        assertThat(getError(client).getErrorCode()).isEqualTo("HTTP_302");
        verify(0, anyRequestedFor(urlEqualTo("/elsewhere")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "to ken", "token\r\nX-Injected: 1", "t\u00f6ken", "Bearer token", "="})
    void malformedTokenIsRejectedWithoutARequestAndWithoutRepeatingIt(String token) {
        var error = catchThrowableOfType(
                () -> client.get("/x", token, Map.class, AccountClientException::new), IllegalArgumentException.class);

        assertThat(error).hasMessage("The bearer token is missing or malformed").hasNoCause();
        verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void bodyThatIsNotJsonIsRejectedWithoutARequest() {
        assertThatIllegalArgumentException().isThrownBy(() -> client.post(
                "/v/{id}", "1", TOKEN, Map.of("k", new Object()), Map.class, AccountClientException::new));
        verify(0, anyRequestedFor(anyUrl()));
    }

    @RepeatedTest(5) // two timers race for this limit
    void slowAnswerTimesOut() {
        stubFor(any(anyUrl()).willReturn(okJson("{}").withFixedDelay(5000)));

        assertTimesOutPromptly(new AwgmentGatewayClient(baseUrl, LONG, SHORT));
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 500})
    void bodyThatStallsTimesOut(int status) throws Exception {
        try (var server = new DripServer(status, false)) {
            assertTimesOutPromptly(new AwgmentGatewayClient(server.url(), LONG, SHORT));
        }
    }

    @Test
    void bodyThatDripsForeverTimesOut() throws Exception {
        try (var server = new DripServer(200, true)) {
            assertTimesOutPromptly(new AwgmentGatewayClient(server.url(), LONG, SHORT));
        }
    }

    @Test
    void unreachableServiceKeepsTheCause() throws Exception {
        int freePort;
        try (var socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }

        var error = getError(new AwgmentGatewayClient("http://localhost:" + freePort, LONG, LONG));

        assertThat(error.getErrorCode()).isEqualTo(AccountClientException.UNREACHABLE);
        assertThat(error.getStatus()).isEmpty();
        assertThat(error).hasCauseInstanceOf(IOException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "gateway", "ftp://gateway", "https://", "https://user:pw@gateway",
            "https://gateway?x=1", "https://gateway#x", "https://gate way"})
    void rejectsUnsafeGatewayUrlWithoutRepeatingIt(String url) {
        assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentGatewayClient(url, LONG, LONG))
                .withMessageStartingWith("gatewayUrl").withMessageNotContaining("user:pw").withNoCause();
    }

    @Test
    void rejectsTimeoutsThatWouldMeanForever() {
        for (var invalid : new Duration[] {Duration.ZERO, Duration.ofSeconds(-1), Duration.ofNanos(1)}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentGatewayClient(baseUrl, invalid, LONG));
            assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentGatewayClient(baseUrl, LONG, invalid));
        }
    }

    private static void assertTimesOutPromptly(AwgmentGatewayClient client) {
        long start = System.nanoTime();

        var error = getError(client);

        assertThat(error.getErrorCode()).isEqualTo(AccountClientException.TIMEOUT);
        assertThat(error).hasCauseInstanceOf(IOException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> get(AwgmentGatewayClient client) {
        return client.get("/x", TOKEN, Map.class, AccountClientException::new);
    }

    private static AccountClientException getError(AwgmentGatewayClient client) {
        return catchThrowableOfType(() -> get(client), AccountClientException.class);
    }

    private static AccountClientException postError(AwgmentGatewayClient client) {
        return catchThrowableOfType(() -> client.post("/v/{id}", "1", TOKEN, Map.of(), Map.class,
                AccountClientException::new), AccountClientException.class);
    }

    private static String stackTraceOf(Throwable error) {
        return Throwables.getStackTrace(error);
    }

    /** Sends headers and the start of a body, then stalls or sends one byte at a time. */
    private static final class DripServer implements AutoCloseable {

        private final ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());

        DripServer(int status, boolean drip) throws IOException {
            Thread.startVirtualThread(() -> {
                try (Socket socket = server.accept(); OutputStream out = socket.getOutputStream()) {
                    out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\n"
                            + "Content-Length: 100000\r\n\r\n{").getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    while (!server.isClosed()) {
                        Thread.sleep(50);
                        if (drip) {
                            out.write(' ');
                            out.flush();
                        }
                    }
                } catch (IOException | InterruptedException ex) {
                    // The client went away, as expected.
                }
            });
        }

        String url() {
            return "http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort();
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
