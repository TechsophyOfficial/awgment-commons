package com.techsophy.tsf.commons.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.techsophy.tsf.commons.security.TestTokens.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ServiceAccountPrincipalDetectorTest {

    private final ServiceAccountPrincipalDetector detector =
            new ServiceAccountPrincipalDetector(List.of("awgment-service-client"));

    @Test
    void acceptsAllowlistedClientWithMatchingClaims() {
        Jwt token = jwt(Map.of("client_id", "awgment-service-client", "azp", "awgment-service-client"));

        assertThat(detector.isVerifiedServiceAccount(token)).isTrue();
        assertThat(detector.verifiedClientId(token)).contains("awgment-service-client");
    }

    static Stream<Map<String, Object>> untrustedClaims() {
        String client = "awgment-service-client";
        return Stream.of(
                Map.of("preferred_username", "service-account-admin"),
                Map.of("preferred_username", "service-account-" + client, "azp", client),
                Map.of("client_id", client),
                Map.of("client_id", client, "azp", "awgment-web"),
                Map.of("client_id", "awgment-web", "azp", client),
                Map.of("client_id", "unknown", "azp", "unknown"),
                Map.of("client_id", "", "azp", ""),
                Map.of("client_id", " ", "azp", " "),
                Map.of("client_id", client.toUpperCase(), "azp", client.toUpperCase()),
                Map.of("client_id", client + " ", "azp", client + " "),
                Map.of("client_id", List.of(client), "azp", List.of(client)));
    }

    @ParameterizedTest
    @MethodSource("untrustedClaims")
    void rejectsSpoofedMismatchedAndUnknownClients(Map<String, Object> claims) {
        assertThat(detector.isVerifiedServiceAccount(jwt(claims))).isFalse();
        assertThat(detector.verifiedClientId(jwt(claims))).isEmpty();
    }

    @Test
    void failsClosedWithoutTokenOrAllowlist() {
        Jwt token = jwt(Map.of("client_id", "awgment-service-client", "azp", "awgment-service-client"));

        assertThat(detector.isVerifiedServiceAccount(null)).isFalse();
        assertThat(new ServiceAccountPrincipalDetector(List.of()).isVerifiedServiceAccount(token)).isFalse();
        assertThatNullPointerException().isThrownBy(() -> new ServiceAccountPrincipalDetector(null));
    }
}
