package com.techsophy.tsf.commons.user;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.techsophy.tsf.commons.client.AccountClientException;
import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
import static com.techsophy.tsf.commons.security.TestTokens.TOKEN_VALUE;
import static com.techsophy.tsf.commons.security.TestTokens.authenticate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@WireMockTest
class AccountProfileClientTest {

    private static final String PATH = "/accounts/v2/users/me";
    private static final String FULL_PROFILE = """
            {
              "id": "7203948572039485720", "keycloakSub": "sub-1", "userName": "jane.doe",
              "emailId": "jane.doe@example.com", "firstName": "Jane", "lastName": "Doe",
              "mobileNumber": "+10000000000", "department": "engineering", "locale": "en", "timezone": "UTC",
              "selfServicePreferences": {"theme": "dark"}, "attributes": {"floor": 3},
              "identitySource": "EXTERNAL_IDP", "idpAlias": "entra", "provisioningMode": "JIT", "status": "ACTIVE",
              "desiredRoles": ["editor"], "desiredGroups": ["reviewers"], "syncStatus": "SYNCED", "version": 4,
              "createdAt": "2026-01-02T03:04:05Z", "updatedAt": "2026-01-02T03:04:06.123456Z",
              "addedLater": true
            }
            """;

    private final AwgmentTokenContext tokenContext = new AwgmentTokenContext();
    private AccountProfileClient client;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wireMock) {
        Duration timeout = Duration.ofSeconds(10);
        client = new AccountProfileClientImpl(
                new AwgmentGatewayClient(wireMock.getHttpBaseUrl(), timeout, timeout), tokenContext);
    }

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsEveryFieldWithTheTokenOfTheCurrentRequest() {
        stubFor(get(PATH).willReturn(okJson(FULL_PROFILE)));
        authenticate(Map.of());

        assertThat(client.getCurrentUser()).isEqualTo(new UserProfile(
                "7203948572039485720", "sub-1", "jane.doe", "jane.doe@example.com", "Jane", "Doe", "+10000000000",
                "engineering", "en", "UTC", Map.of("theme", "dark"), Map.of("floor", 3), "EXTERNAL_IDP", "entra",
                "JIT", "ACTIVE", List.of("editor"), List.of("reviewers"), "SYNCED", 4L,
                Instant.parse("2026-01-02T03:04:05Z"), Instant.parse("2026-01-02T03:04:06.123456Z")));
        verify(getRequestedFor(urlEqualTo(PATH))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_VALUE)));
    }

    @Test
    void usesAnExplicitTokenInsteadOfTheCurrentOne() {
        stubFor(get(PATH).willReturn(okJson("{\"id\":\"1\"}")));
        authenticate(Map.of());

        UserProfile profile = client.getCurrentUser("other-token");

        assertThat(profile.firstName()).isNull();
        assertThat(profile.attributes()).isEmpty();
        assertThat(profile.desiredRoles()).isEmpty();
        verify(getRequestedFor(urlEqualTo(PATH)).withHeader("Authorization", equalTo("Bearer other-token")));
    }

    @Test
    void requiresAnAuthenticatedRequest() {
        assertThatExceptionOfType(SecurityException.class).isThrownBy(client::getCurrentUser);
    }

    @Test
    void unknownUserHasItsOwnException() {
        stubFor(get(PATH).willReturn(aResponse().withStatus(404)
                .withBody("{\"errorCode\":\"USER_NOT_FOUND\",\"detail\":\"No such user.\"}")));

        var error = catchThrowableOfType(
                () -> client.getCurrentUser("other-token"), UserDetailsNotFoundException.class);

        assertThat(error.getErrorCode()).isEqualTo("USER_NOT_FOUND");
        assertThat(error.getMessage()).contains("No such user.");
    }

    @Test
    void otherFailuresAreNotReportedAsAnUnknownUser() {
        stubFor(get(PATH).willReturn(aResponse().withStatus(403)));

        assertThatThrownBy(() -> client.getCurrentUser("other-token")).isExactlyInstanceOf(AccountClientException.class);
    }

    @Test
    void profileIsImmutableAndItsTextHoldsNoPersonalData() {
        Map<String, Object> attributes = new HashMap<>(Map.of("floor", 3));
        attributes.put("empty", null);
        List<String> roles = new ArrayList<>(Arrays.asList("editor", null));
        var profile = new UserProfile("1", "sub-1", "jane.doe", "jane.doe@example.com", "Jane", "Doe", "+100", null,
                null, null, null, attributes, null, null, null, "ACTIVE", roles, null, null, 1L, null, null);
        attributes.clear();
        roles.clear();

        assertThat(profile.attributes()).containsEntry("floor", 3).containsEntry("empty", null);
        assertThat(profile.desiredRoles()).containsExactly("editor");
        assertThatThrownBy(() -> profile.attributes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> profile.desiredRoles().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(profile).hasToString("UserProfile[id=1, status=ACTIVE, version=1]");
    }

    @Test
    void userDetailsBridgeDelegates() {
        stubFor(get(PATH).willReturn(okJson("{\"id\":\"101\"}")));
        var userDetails = new UserDetails(tokenContext, client);
        assertThat(userDetails.getToken()).isEmpty();

        authenticate(Map.of("iss", "https://idp.example.com/realms/acme",
                "preferred_username", "jane.doe", "userId", "101"));

        assertThat(userDetails.getToken()).contains(TOKEN_VALUE);
        assertThat(userDetails.getIssuer()).contains("https://idp.example.com/realms/acme");
        assertThat(userDetails.getTokenUsername()).contains("jane.doe");
        assertThat(userDetails.getUserId()).contains("101");
        assertThat(userDetails.getUserProfile().id()).isEqualTo("101");
    }
}
