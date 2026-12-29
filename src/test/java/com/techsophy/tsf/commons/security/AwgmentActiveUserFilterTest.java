package com.techsophy.tsf.commons.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.techsophy.tsf.commons.security.TestTokens.TOKEN_VALUE;
import static com.techsophy.tsf.commons.security.TestTokens.authenticate;
import static com.techsophy.tsf.commons.security.TestTokens.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class AwgmentActiveUserFilterTest {

    private final ServiceAccountPrincipalDetector detector =
            new ServiceAccountPrincipalDetector(List.of("awgment-service-client"));
    private final AwgmentActiveUserFilter filter =
            new AwgmentActiveUserFilter(detector, List.of("/actuator/health/**", "public/info"));

    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void admitsActiveUsers() throws Exception {
        authenticate(Map.of("awgment_status", "ACTIVE"));

        assertThat(isAdmitted("/orders")).isTrue();
    }

    @Test
    void admitsVerifiedServiceAccounts() throws Exception {
        authenticate(Map.of("client_id", "awgment-service-client", "azp", "awgment-service-client"));

        assertThat(isAdmitted("/orders")).isTrue();
    }

    @Test
    void rejectsSpoofedServiceAccountUsername() throws Exception {
        authenticate(Map.of("preferred_username", "service-account-admin", "azp", "awgment-service-client"));

        assertThat(isAdmitted("/orders")).isFalse();
        assertThat(problem().path("errorCode").asText()).isEqualTo("ACCESS_PENDING_APPROVAL");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "null, ACCESS_PENDING_APPROVAL, access-pending-approval",
            "PENDING_APPROVAL, ACCESS_PENDING_APPROVAL, access-pending-approval",
            "'', ACCESS_PENDING_APPROVAL, access-pending-approval",
            "active, ACCESS_PENDING_APPROVAL, access-pending-approval",
            "' ACTIVE', ACCESS_PENDING_APPROVAL, access-pending-approval",
            "UNKNOWN, ACCESS_PENDING_APPROVAL, access-pending-approval",
            "REJECTED, ACCESS_REJECTED, access-rejected",
            "DISABLED, ACCESS_DISABLED, access-disabled"})
    void rejectsEveryOtherStatusWithProblemDetailAndSecurityHeaders(String status, String errorCode, String type)
            throws Exception {
        Map<String, Object> claims = new HashMap<>();
        if (status != null) {
            claims.put("awgment_status", status);
        }
        authenticate(claims);

        assertThat(isAdmitted("/orders")).isFalse();

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache, no-store, max-age=0, must-revalidate");
        assertThat(response.getHeader("Content-Security-Policy")).contains("default-src 'none'");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeader("Permissions-Policy")).isNotBlank();

        JsonNode problem = problem();
        assertThat(problem.path("status").asInt()).isEqualTo(403);
        assertThat(problem.path("errorCode").asText()).isEqualTo(errorCode);
        assertThat(problem.path("type").asText()).isEqualTo("https://awgment.dev/errors/" + type);
        assertThat(problem.path("instance").asText()).isEqualTo("/orders");
        assertThat(problem.path("title").asText()).isNotBlank();
        assertThat(problem.path("timestamp").asText()).isNotBlank();
        assertThat(response.getContentAsString()).doesNotContain(TOKEN_VALUE);
    }

    @Test
    void rejectsStatusThatIsNotText() throws Exception {
        authenticate(Map.of("awgment_status", List.of("ACTIVE")));

        assertThat(isAdmitted("/orders")).isFalse();
    }

    @Test
    void checksJwtPrincipalsOfOtherAuthenticationTypes() throws Exception {
        authenticate(new TestingAuthenticationToken(jwt(Map.of()), "n/a", "ROLE_USER"));

        assertThat(isAdmitted("/orders")).isFalse();
    }

    @Test
    void leavesRequestsWithoutJwtToTheSecurityRules() throws Exception {
        assertThat(isAdmitted("/orders")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/public/info"})
    void skipsExcludedPaths(String uri) throws Exception {
        authenticate(Map.of());

        assertThat(isAdmitted(uri)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/actuator/healthy",
            "/actuator/env",
            "/x/actuator/health",
            "/actuator/health/../env",
            "/actuator/health/..;/env",
            "/actuator/health/..;x=1/env",
            "/actuator/health/%2e%2e/env",
            "/actuator/health/%2E./env",
            "/actuator/health/%252e%252e/env",
            "/actuator/health/..%2fenv",
            "/actuator/health/x%2f..%2f..%2fenv",
            "/actuator/health/..%5cenv",
            "/actuator/health/..%3b/env",
            "/actuator/health/./env",
            "/actuator/health/%zz",
            "/orders;/actuator/health"})
    void pathTricksDoNotReachTheExclusion(String uri) throws Exception {
        authenticate(Map.of());

        assertThat(isAdmitted(uri)).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void matchesExclusionsRelativeToTheContextPath() throws Exception {
        authenticate(Map.of());
        var request = new MockHttpServletRequest("GET", "/app/actuator/health");
        request.setContextPath("/app");
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void requiresItsCollaborators() {
        assertThatNullPointerException().isThrownBy(() -> new AwgmentActiveUserFilter(null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> new AwgmentActiveUserFilter(detector, null));
    }

    private boolean isAdmitted(String uri) throws Exception {
        var chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", uri), response, chain);
        return chain.getRequest() != null;
    }

    private JsonNode problem() throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString());
    }
}
