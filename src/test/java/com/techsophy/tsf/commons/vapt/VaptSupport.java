package com.techsophy.tsf.commons.vapt;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.techsophy.tsf.commons.security.TestIdentityProvider;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

/** Starts {@link AttackTarget} once for all security tests, with a stubbed account service behind it. */
@SpringBootTest(classes = AttackTarget.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class VaptSupport {

    /** Shared by all subclasses, because they share one application. */
    static final WireMockServer ACCOUNT_SERVICE = new WireMockServer(wireMockConfig().dynamicPort());

    static {
        ACCOUNT_SERVICE.start();
    }

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        TestIdentityProvider.settings(ACCOUNT_SERVICE.baseUrl())
                .forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void resetAccountService() {
        ACCOUNT_SERVICE.resetAll();
    }

    /** An answer exactly as it was sent. */
    record Reply(int status, String head, String body) {
    }

    Reply get(String path, String token) throws IOException {
        return send("GET", path, token, "");
    }

    Reply post(String path, String token, String json) throws IOException {
        return send("POST", path, token, json);
    }

    /** Writes the request by hand, because HTTP clients clean up suspicious paths before sending them. */
    private Reply send(String method, String path, String token, String body) throws IOException {
        try (var socket = new Socket("localhost", port)) {
            socket.setSoTimeout(10_000);
            String authorization = token == null ? "" : "Authorization: Bearer " + token + "\r\n";
            socket.getOutputStream().write((method + " " + path + " HTTP/1.0\r\nHost: localhost\r\n" + authorization
                    + "Content-Type: application/json\r\nContent-Length: " + body.length() + "\r\n\r\n" + body)
                    .getBytes(StandardCharsets.US_ASCII));
            String answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int end = answer.indexOf("\r\n\r\n");
            return new Reply(Integer.parseInt(answer.split(" ", 3)[1]), answer.substring(0, end),
                    answer.substring(end + 4));
        }
    }
}
