package com.techsophy.tsf.commons.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.techsophy.tsf.commons.security.TestTokens.TOKEN_VALUE;
import static com.techsophy.tsf.commons.security.TestTokens.authenticate;
import static com.techsophy.tsf.commons.security.TestTokens.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class AwgmentTokenContextTest {

    private static final String PREFIX = "https://idp.example.com";

    private final AwgmentTokenContext context = new AwgmentTokenContext(PREFIX, "awgment-app-client");

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsEveryClaim() {
        authenticate(Map.of(
                "iss", PREFIX + "/realms/acme",
                "sub", "subject",
                "preferred_username", "jane.doe",
                "userId", 101L,
                "awgment_status", "ACTIVE",
                "resource_access", Map.of("awgment-app-client", Map.of("roles", List.of("editor")))));

        assertThat(context.getToken()).contains(TOKEN_VALUE);
        assertThat(context.getIssuer()).contains(PREFIX + "/realms/acme");
        assertThat(context.getSubject()).contains("subject");
        assertThat(context.getUsername()).contains("jane.doe");
        assertThat(context.getUserId()).contains("101");
        assertThat(context.getAwgmentStatus()).contains("ACTIVE");
        assertThat(context.getTenantId()).contains("acme");
        assertThat(context.getTrustedClientRoles()).containsExactly("editor");
        assertThat(context.getClientRoles("other")).isEmpty();
    }

    @Test
    void missingClaimsAreEmptyAndNeverTheTextNull() {
        authenticate(Map.of());

        assertThat(context.getToken()).contains(TOKEN_VALUE);
        assertNoClaims();
    }

    @Test
    void blankAndStructuredClaimsAreEmpty() {
        authenticate(Map.of("iss", "", "sub", " ", "preferred_username", "\t",
                "userId", List.of("101"), "awgment_status", Map.of("value", "ACTIVE")));

        assertNoClaims();
    }

    @Test
    void noAuthenticationGivesNoIdentity() {
        assertThat(context.getToken()).isEmpty();
        assertNoClaims();
    }

    @Test
    void anonymousAuthenticationGivesNoIdentity() {
        authenticate(new AnonymousAuthenticationToken(
                "key", jwt(Map.of("userId", "101")), AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(context.getToken()).isEmpty();
        assertNoClaims();
    }

    @Test
    void unauthenticatedTokenGivesNoIdentity() {
        var authentication = new JwtAuthenticationToken(jwt(Map.of("userId", "101")), List.of());
        authentication.setAuthenticated(false);
        authenticate(authentication);

        assertThat(context.getToken()).isEmpty();
        assertThat(context.getUserId()).isEmpty();
    }

    @Test
    void supportsJwtAndOAuth2UserPrincipalsOfOtherAuthentications() {
        authenticate(new TestingAuthenticationToken(jwt(Map.of("userId", "101")), "n/a", "ROLE_USER"));
        assertThat(context.getUserId()).contains("101");

        var user = new DefaultOAuth2User(List.of(), Map.of("name", "jane.doe"), "name");
        authenticate(new TestingAuthenticationToken(user, "n/a", "ROLE_USER"));
        assertThat(context.getUsername()).contains("jane.doe");
        assertThat(context.getToken()).isEmpty();
    }

    @Test
    void untrustedIssuerGivesNoTenant() {
        authenticate(Map.of("iss", "https://idp.example.com@evil.example/realms/acme"));

        assertThat(context.getTenantId()).isEmpty();
    }

    @Test
    void unconfiguredContextResolvesNeitherTenantNorTrustedRoles() {
        var unconfigured = new AwgmentTokenContext();
        authenticate(Map.of("iss", PREFIX + "/realms/acme",
                "resource_access", Map.of("awgment-app-client", Map.of("roles", List.of("editor")))));

        assertThat(unconfigured.getTenantId()).isEmpty();
        assertThat(unconfigured.getTrustedClientRoles()).isEmpty();
    }

    @Test
    void rejectsUnsafeIssuerPrefixAtConstruction() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentTokenContext("not-a-url", null));
    }

    /** Requests that share pooled threads, or run on virtual threads, only ever see their own identity. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void identityNeverLeaksBetweenRequests(boolean virtualThreads) throws Exception {
        try (ExecutorService executor = virtualThreads
                ? Executors.newVirtualThreadPerTaskExecutor() : Executors.newFixedThreadPool(4)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                String userId = String.valueOf(i);
                boolean hasUserId = i % 2 == 0;
                results.add(executor.submit(() -> {
                    try {
                        authenticate(hasUserId ? Map.of("userId", userId) : Map.of());
                        boolean first = context.getUserId().equals(Optional.of(userId)) == hasUserId;
                        Thread.yield();
                        return first && context.getUserId().isPresent() == hasUserId;
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                }));
            }
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        }
    }

    private void assertNoClaims() {
        assertThat(context.getIssuer()).isEmpty();
        assertThat(context.getSubject()).isEmpty();
        assertThat(context.getUsername()).isEmpty();
        assertThat(context.getUserId()).isEmpty();
        assertThat(context.getAwgmentStatus()).isEmpty();
        assertThat(context.getTenantId()).isEmpty();
        assertThat(context.getTrustedClientRoles()).isEmpty();
    }
}
