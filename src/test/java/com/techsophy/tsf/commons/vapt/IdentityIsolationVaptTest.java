package com.techsophy.tsf.commons.vapt;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.techsophy.tsf.commons.security.TestIdentityProvider;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

/** OWASP API1 (broken object level authorization): a request must never see the identity of another one. */
class IdentityIsolationVaptTest {

    private static final int USERS = 50;
    private static final int REQUESTS = 2_000;

    /** Answers with the token it received, which shows whose token the library passed on. */
    @RegisterExtension
    static final WireMockExtension ACCOUNT_SERVICE = WireMockExtension.newInstance().options(wireMockConfig()
            .dynamicPort().globalTemplating(true).disableRequestJournal().containerThreads(64)).build();

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void parallelRequestsKeepTheirOwnIdentity(boolean virtualThreads) throws Exception {
        ACCOUNT_SERVICE.stubFor(get("/accounts/v2/users/me").willReturn(
                okJson("{\"id\":\"{{request.headers.Authorization}}\"}").withFixedDelay(5)));
        List<String> tokens = new ArrayList<>();
        for (int user = 0; user < USERS; user++) {
            tokens.add(TestIdentityProvider.token(Map.of("awgment_status", "ACTIVE", "userId", "id-" + user,
                    "preferred_username", "user-" + user,
                    "iss", TestIdentityProvider.URL + "/realms/tenant_" + user)));
        }
        Map<String, Object> settings = new HashMap<>(TestIdentityProvider.settings(ACCOUNT_SERVICE.baseUrl()));
        settings.put("server.port", 0);
        settings.put("spring.threads.virtual.enabled", virtualThreads);
        settings.put("server.tomcat.threads.max", 8); // few platform threads, so that each one is reused often

        var clientLimit = new Semaphore(64);
        try (var app = new SpringApplicationBuilder(AttackTarget.class).properties(settings).run();
             var client = HttpClient.newHttpClient();
             var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            String url = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");
            List<Future<String>> answers = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                // Every third request has no token: it must not find the identity of an earlier one.
                var request = i % 3 == 0
                        ? HttpRequest.newBuilder(URI.create(url + "/open/identity"))
                        : HttpRequest.newBuilder(URI.create(url + "/whoami"))
                                .header("Authorization", "Bearer " + tokens.get(i % USERS));
                answers.add(pool.submit(() -> {
                    clientLimit.acquire();
                    try {
                        return client.send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
                    } finally {
                        clientLimit.release();
                    }
                }));
            }
            for (int i = 0; i < REQUESTS; i++) {
                int user = i % USERS;
                String identity = "tenant_" + user + " id-" + user + " user-" + user + " []";
                assertThat(answers.get(i).get()).isEqualTo(i % 3 == 0 ? "- - - []"
                        : virtualThreads + "\n" + identity + "\nBearer " + tokens.get(user) + "\n" + identity);
            }
        }
    }
}
