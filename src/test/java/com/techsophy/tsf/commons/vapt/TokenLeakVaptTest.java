package com.techsophy.tsf.commons.vapt;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER;
import static com.techsophy.tsf.commons.security.TestIdentityProvider.token;
import static org.assertj.core.api.Assertions.assertThat;

/** Tokens must not appear in logs or answers, even when everything is logged at TRACE. */
@ExtendWith(OutputCaptureExtension.class)
class TokenLeakVaptTest extends VaptSupport {

    private final String active = token(Map.of("awgment_status", "ACTIVE", "userId", "101"));
    private final String disabled = token(Map.of("awgment_status", "DISABLED"));

    /** Set here and not as properties, because every application that starts resets the levels of the whole JVM. */
    @BeforeEach
    void logEverything() {
        setLevel(LogLevel.TRACE);
    }

    @AfterEach
    void restoreLevels() {
        setLevel(null);
    }

    private static void setLevel(LogLevel level) {
        var logging = LoggingSystem.get(TokenLeakVaptTest.class.getClassLoader());
        for (String logger : List.of("com.techsophy", "org.springframework.security", "org.springframework.web",
                "org.springframework.http")) {
            logging.setLogLevel(logger, level);
        }
    }

    @Test
    void tokensNeverAppearInLogsOrAnswers(CapturedOutput output) throws Exception {
        ACCOUNT_SERVICE.stubFor(any(anyUrl()).willReturn(okJson("{\"id\":\"101\"}")));
        Reply success = get("/whoami", active);
        Reply refused = get("/secret", disabled);
        Reply invalid = get("/secret", active + "x");
        Reply malformed = get("/secret", active + "!");

        ACCOUNT_SERVICE.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(500)
                .withBody("{\"errorCode\":\"INTERNAL_ERROR\",\"detail\":\"failed for " + active + "\"}")));
        Reply echoed = get("/whoami", active);
        ACCOUNT_SERVICE.stubFor(any(anyUrl()).willReturn(okJson("not json " + active)));
        Reply unreadable = get("/whoami", active);
        ACCOUNT_SERVICE.stubFor(any(anyUrl()).willReturn(aResponse().withFault(CONNECTION_RESET_BY_PEER)));
        Reply broken = get("/whoami", active);

        assertThat(List.of(success, refused, invalid, malformed, echoed, unreadable, broken))
                .extracting(Reply::status).containsExactly(200, 403, 401, 401, 502, 502, 502);
        assertThat(echoed.body()).contains("INTERNAL_ERROR: failed for [token]");
        // Shows that the logs of the library and of Spring Security are really captured.
        assertThat(output).contains("Request refused: ACCESS_DISABLED").contains("BearerTokenAuthenticationFilter");

        for (String token : List.of(active, disabled)) {
            for (String part : token.split("\\.")) {
                if (part.length() > 60) { // the header is the same for every token
                    assertThat(output.getAll()).doesNotContain(part.substring(0, 60));
                }
            }
            assertThat(List.of(success, refused, invalid, malformed, echoed, unreadable, broken))
                    .noneMatch(reply -> (reply.head() + reply.body()).contains(token));
        }
        assertThat(output).doesNotContain("\tat com.techsophy");
    }
}
