package com.techsophy.tsf.commons.vapt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.PlainJWT;
import com.techsophy.tsf.commons.security.TestIdentityProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.techsophy.tsf.commons.security.TestIdentityProvider.SERVICE_CLIENT;
import static com.techsophy.tsf.commons.security.TestIdentityProvider.URL;
import static com.techsophy.tsf.commons.security.TestIdentityProvider.token;
import static org.assertj.core.api.Assertions.assertThat;

/** OWASP API2 (broken authentication) and API5 (broken function level authorization). */
class AuthenticationVaptTest extends VaptSupport {

    private static final Map<String, Object> ACTIVE = Map.of("awgment_status", "ACTIVE");

    @Test
    void validTokensPass() throws Exception {
        assertThat(get("/secret", token(ACTIVE)).status()).isEqualTo(200);
        assertThat(get("/secret", token(Map.of("client_id", SERVICE_CLIENT, "azp", SERVICE_CLIENT))).status())
                .isEqualTo(200);
    }

    @Test
    void forgedSignaturesAreRefused() throws Exception {
        String valid = token(ACTIVE);
        String[] parts = valid.split("\\.");
        String[] admin = token(Map.of("awgment_status", "ACTIVE", "userId", "1")).split("\\.");
        List<String> forged = List.of(
                new PlainJWT(TestIdentityProvider.claims(ACTIVE)).serialize(), // alg: none
                parts[0] + "." + parts[1] + ".",
                parts[0] + "." + admin[1] + "." + parts[2], // claims of another token
                token(ACTIVE, JWSAlgorithm.RS256, new RSASSASigner(TestIdentityProvider.newKeys().getPrivate())),
                token(ACTIVE, JWSAlgorithm.HS256, new MACSigner( // the public key, used as a shared secret
                        TestIdentityProvider.publicKeyPem().getBytes(StandardCharsets.US_ASCII))));

        for (String token : forged) {
            assertThat(get("/secret", token).status()).as(token).isEqualTo(401);
        }
        assertThat(get("/secret", null).status()).isEqualTo(401);
    }

    static Stream<Map<String, Object>> untrustedClaims() {
        return Stream.of(
                claim("exp", Date.from(Instant.now().minusSeconds(120))),
                claim("nbf", Date.from(Instant.now().plusSeconds(120))),
                claim("aud", null),
                claim("aud", "other"),
                claim("aud", List.of("orders-admin", "ORDERS")),
                claim("iss", null),
                claim("iss", URL),
                claim("iss", URL + "/realms/"),
                claim("iss", URL + "/realms/acme/"),
                claim("iss", URL + "/realms/acme/../beta"),
                claim("iss", URL + "/realms/acme?x=y"),
                claim("iss", URL + "/realms/master"),
                claim("iss", URL + "/realms/pg_catalog"),
                claim("iss", URL + "/realms/information_schema"),
                claim("iss", URL + "/realms/acme;drop"),
                claim("iss", URL + "@evil.example/realms/acme"),
                claim("iss", URL + ".evil.example/realms/acme"),
                claim("iss", "http://idp.example.com/realms/acme"),
                claim("iss", "https://evil.example/realms/acme"));
    }

    @ParameterizedTest
    @MethodSource("untrustedClaims")
    void correctlySignedTokensWithUntrustedClaimsAreRefused(Map<String, Object> claims) throws Exception {
        assertThat(get("/secret", token(claims)).status()).isEqualTo(401);
    }

    static Stream<Map<String, Object>> notAdmitted() {
        return Stream.of(
                Map.of(),
                Map.of("awgment_status", "PENDING_APPROVAL"),
                Map.of("awgment_status", "REJECTED"),
                Map.of("awgment_status", "DISABLED"),
                Map.of("awgment_status", "active"),
                Map.of("awgment_status", List.of("ACTIVE")),
                Map.of("status", "ACTIVE"),
                Map.of("preferred_username", "service-account-" + SERVICE_CLIENT),
                Map.of("preferred_username", "service-account-" + SERVICE_CLIENT, "azp", SERVICE_CLIENT),
                Map.of("client_id", SERVICE_CLIENT),
                Map.of("client_id", SERVICE_CLIENT, "azp", "web"),
                Map.of("client_id", "web", "azp", SERVICE_CLIENT),
                Map.of("client_id", "svc-unknown", "azp", "svc-unknown"),
                Map.of("client_id", List.of(SERVICE_CLIENT), "azp", List.of(SERVICE_CLIENT)));
    }

    @ParameterizedTest
    @MethodSource("notAdmitted")
    void inactiveUsersAndFalseServiceAccountsAreRefused(Map<String, Object> claims) throws Exception {
        Reply reply = get("/secret", token(claims));

        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.body()).contains("\"errorCode\":\"ACCESS_");
        assertThat(reply.head())
                .contains("application/problem+json")
                .containsIgnoringCase("X-Content-Type-Options: nosniff")
                .containsIgnoringCase("X-Frame-Options: DENY")
                .containsIgnoringCase("Cache-Control: no-cache, no-store")
                .containsIgnoringCase("Content-Security-Policy: default-src 'none'")
                .containsIgnoringCase("Referrer-Policy: no-referrer");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/open/../secret", "/open/..;/secret", "/open/%2e%2e/secret", "/open/..%2fsecret",
            "/open/%252e%252e/secret", "/open/..%5csecret", "//open/../secret", "/secret;/open/x", "/secret?/open/x",
            "/secret%00/open/x", "/secret/", "/SECRET"})
    void pathTricksNeverReachDataWithAnInactiveUser(String path) throws Exception {
        Reply reply = get(path, token(Map.of("awgment_status", "DISABLED", "userId", "victim")));

        assertThat(reply.status()).isGreaterThanOrEqualTo(400);
        assertThat(reply.body()).doesNotContain("victim");
    }

    private static Map<String, Object> claim(String name, Object value) {
        Map<String, Object> claims = new HashMap<>(ACTIVE);
        claims.put(name, value);
        return claims;
    }
}
