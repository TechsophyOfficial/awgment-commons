package com.techsophy.tsf.commons.user;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@WireMockTest
class UserDetailsTest {

    private static final String LOGGED_IN_PATH = "/accounts/v1/users/loggedIn";
    private static final String LOGGED_IN_BODY = """
            {
              "data": {
                "userData": {
                  "userName": "jane.doe",
                  "firstName": "Jane",
                  "lastName": "Doe",
                  "mobileNumber": "+10000000000",
                  "emailId": "jane.doe@example.com",
                  "department": "engineering",
                  "groups": ["reviewers"],
                  "roles": []
                },
                "userId": "202",
                "version": "1"
              },
              "success": true,
              "message": "ok"
            }
            """;

    private UserDetails userDetails;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wireMock) {
        userDetails = new UserDetails(wireMock.getHttpBaseUrl());
    }

    @AfterEach
    void clearIdentity() {
        userDetails.unload();
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsTokenIssuerAndUsernameFromJwt() {
        authenticate(jwt(Map.of("iss", "https://idp.example.com/realms/acme", "preferred_username", "jane.doe")));

        assertThat(userDetails.getToken()).contains("test-token");
        assertThat(userDetails.getIssuer()).contains("https://idp.example.com/realms/acme");
        assertThat(userDetails.getTokenUsername()).contains("jane.doe");
    }

    @Test
    void readsUsernameFromOAuth2User() {
        var user = new DefaultOAuth2User(List.of(), Map.of("name", "jane.doe"), "name");
        authenticate(new TestingAuthenticationToken(user, "n/a", "ROLE_USER"));

        assertThat(userDetails.getTokenUsername()).contains("jane.doe");
    }

    @Test
    void unknownPrincipalTypeHasNoUsername() {
        authenticate(new TestingAuthenticationToken("jane.doe", "n/a", "ROLE_USER"));

        assertThat(userDetails.getTokenUsername()).isEmpty();
    }

    @Test
    void missingAuthenticationYieldsNoIdentity() {
        assertThat(userDetails.getToken()).isEmpty();
        assertThat(userDetails.getIssuer()).isEmpty();
        assertThat(userDetails.getUserId()).isEmpty();
        assertThatThrownBy(userDetails::getTokenUsername).isInstanceOf(SecurityException.class);
    }

    @Test
    void anonymousAuthenticationYieldsNoIdentity() {
        authenticate(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(userDetails.getToken()).isEmpty();
        assertThat(userDetails.getUserId()).isEmpty();
    }

    @Test
    void readsUserIdFromClaim() {
        authenticate(jwt(Map.of("userId", "101")));

        assertThat(userDetails.getUserId()).contains("101");
        assertThat(userDetails.getUserId()).contains("101");
    }

    @Test
    void looksUpUserIdWhenClaimIsAbsent() {
        stubFor(get(LOGGED_IN_PATH).willReturn(okJson(LOGGED_IN_BODY)));
        authenticate(jwt(Map.of("sub", "subject")));

        assertThat(userDetails.getUserId()).contains("202");
    }

    @Test
    void userIdIsEmptyWhenLookupFails() {
        stubFor(get(LOGGED_IN_PATH).willReturn(aResponse().withStatus(500)));
        authenticate(jwt(Map.of("sub", "subject")));

        assertThat(userDetails.getUserId()).isEmpty();
    }

    @Test
    void fetchesUserDetailsWithBearerToken() {
        stubFor(get(LOGGED_IN_PATH).willReturn(okJson(LOGGED_IN_BODY)));
        authenticate(jwt(Map.of("sub", "subject")));

        UserFormDataDefinition result = userDetails.getUserDetails();

        assertThat(result.getUserId()).isEqualTo("202");
        assertThat(result.getUserDetails().getEmailId()).isEqualTo("jane.doe@example.com");
        assertThat(result.getUserDetails().getGroups()).containsExactly("reviewers");
        verify(getRequestedFor(urlEqualTo(LOGGED_IN_PATH)).withHeader("Authorization", equalTo("Bearer test-token")));
    }

    @Test
    void failedLookupIsReportedAsTypedException() {
        stubFor(get(LOGGED_IN_PATH).willReturn(aResponse().withStatus(404)));
        authenticate(jwt(Map.of("sub", "subject")));

        assertThatThrownBy(userDetails::getUserDetails).isInstanceOf(UserDetailsNotFoundException.class);
    }

    private static Jwt jwt(Map<String, Object> claims) {
        return Jwt.withTokenValue("test-token").header("alg", "none").claims(c -> c.putAll(claims)).build();
    }

    private static void authenticate(Jwt jwt) {
        authenticate(new JwtAuthenticationToken(jwt, List.of()));
    }

    private static void authenticate(Authentication authentication) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
