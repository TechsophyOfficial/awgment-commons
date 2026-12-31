package com.techsophy.tsf.commons.config;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.techsophy.tsf.commons.acl.AclEvaluator;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import com.techsophy.tsf.commons.security.TestIdentityProvider;
import com.techsophy.tsf.commons.user.AccountProfileClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.techsophy.tsf.commons.security.TestIdentityProvider.token;
import static org.assertj.core.api.Assertions.assertThat;

/** A service that only adds this library: real server, real Spring Security, signed tokens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmbeddedServerTest {

    @RegisterExtension
    static final WireMockExtension GATEWAY =
            WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        TestIdentityProvider.settings(GATEWAY.baseUrl()).forEach((name, value) -> registry.add(name, () -> value));
    }

    @Test
    void activeUserReachesTheServiceAndItsTokenIsPassedOn() throws Exception {
        GATEWAY.stubFor(get("/accounts/v2/users/me").willReturn(okJson("{\"id\":\"101\",\"department\":\"sales\"}")));
        GATEWAY.stubFor(post("/accounts/v2/acl/7/evaluate")
                .willReturn(okJson("{\"name\":\"a\",\"read\":{\"decision\":\"allow\",\"effectiveAllowed\":true}}")));
        String token = token(Map.of("awgment_status", "ACTIVE", "userId", "101"));

        var response = call("/orders", token);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("acme 101 sales true");
        GATEWAY.verify(getRequestedFor(urlEqualTo("/accounts/v2/users/me"))
                .withHeader("Authorization", equalTo("Bearer " + token)));
    }

    @Test
    void userWhoIsNotActiveIsRefused() throws Exception {
        var response = call("/orders", token(Map.of("awgment_status", "DISABLED")));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Content-Type")).get().asString()
                .startsWith("application/problem+json");
        assertThat(response.headers().allValues("Cache-Control")).hasSize(1);
        assertThat(response.headers().allValues("X-Frame-Options")).containsExactly("DENY");
        assertThat(response.body()).contains("ACCESS_DISABLED");
        assertThat(call("/orders", token(Map.of())).body()).contains("ACCESS_PENDING_APPROVAL");
    }

    @Test
    void serviceAccountsAndExcludedPathsPass() throws Exception {
        assertThat(call("/ping", token(Map.of("client_id", "svc-a", "azp", "svc-a"))).statusCode()).isEqualTo(200);
        assertThat(call("/ping", token(Map.of("client_id", "svc-b", "azp", "svc-b"))).statusCode()).isEqualTo(403);
        assertThat(call("/open/ping", token(Map.of())).statusCode()).isEqualTo(200);
    }

    @Test
    void untrustedTokensAreRefusedBySpringSecurity() throws Exception {
        assertThat(call("/ping", null).statusCode()).isEqualTo(401);
        assertThat(call("/ping", token(Map.of("awgment_status", "ACTIVE", "aud", "other"))).statusCode())
                .isEqualTo(401);
        assertThat(call("/ping", token(Map.of("awgment_status", "ACTIVE",
                "iss", "https://idp.example.com@evil.example/realms/acme"))).statusCode()).isEqualTo(401);
        String valid = token(Map.of("awgment_status", "ACTIVE"));
        assertThat(call("/ping", valid).statusCode()).isEqualTo(200);
        String forged = valid.substring(0, valid.lastIndexOf('.') + 1) + "AAAA";
        assertThat(call("/ping", forged).statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> call(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SpringBootApplication
    @RestController
    static class TestService {

        private final AwgmentTokenContext tokenContext;
        private final AccountProfileClient profiles;
        private final AclEvaluator acls;

        TestService(AwgmentTokenContext tokenContext, AccountProfileClient profiles, AclEvaluator acls) {
            this.tokenContext = tokenContext;
            this.profiles = profiles;
            this.acls = acls;
        }

        @GetMapping("/orders")
        String orders() {
            return String.join(" ", tokenContext.getTenantId().orElse("?"), tokenContext.getUserId().orElse("?"),
                    profiles.getCurrentUser().department(), String.valueOf(acls.getRead("7", null).isAllowed()));
        }

        @GetMapping({"/ping", "/open/ping"})
        String ping() {
            return "pong";
        }
    }
}
