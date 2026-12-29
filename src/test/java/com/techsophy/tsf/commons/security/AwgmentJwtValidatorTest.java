package com.techsophy.tsf.commons.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.techsophy.tsf.commons.security.TestTokens.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AwgmentJwtValidatorTest {

    private static final String PREFIX = "https://idp.example.com";
    private static final String ISSUER = PREFIX + "/realms/acme";
    private static final String AUDIENCE = "awgment-account";

    private final AwgmentJwtValidator validator = new AwgmentJwtValidator(PREFIX, AUDIENCE);

    @Test
    void acceptsTrustedIssuerAndAudience() {
        assertThat(validator.validate(jwt(Map.of("iss", ISSUER, "aud", List.of("other", AUDIENCE)))).hasErrors())
                .isFalse();
        assertThat(validator.validate(jwt(Map.of("iss", ISSUER, "aud", AUDIENCE))).hasErrors()).isFalse();
    }

    @Test
    void acceptsAnIssuerConvertedToUrl() throws Exception {
        Jwt token = jwt(Map.of("iss", URI.create(ISSUER).toURL(), "aud", List.of(AUDIENCE)));

        assertThat(validator.validate(token).hasErrors()).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "https://idp.example.com@evil.example/realms/acme",
            "https://user:secret@idp.example.com/realms/acme",
            "https://idp.example.com.evil.example/realms/acme",
            "https://evil.example/realms/acme",
            "https://evil.example/?x=https://idp.example.com/realms/acme",
            "http://idp.example.com/realms/acme",
            "https://idp.example.com:8443/realms/acme",
            "https://IDP.example.com/realms/acme",
            "https://idp.example.com/auth/realms/acme",
            "https://idp.example.com/realms/",
            "https://idp.example.com/realms/acme/",
            "https://idp.example.com/realms/acme/../other",
            "https://idp.example.com/realms/acme?x=1",
            "https://idp.example.com/realms/acme#x",
            "https://idp.example.com/realms/%61cme",
            "https://idp.example.com/realms/acme\n",
            "https://idp.example.com/realms/master",
            "https://idp.example.com/realms/pg_catalog",
            "https://idp.example.com/realms/Acme"})
    void rejectsUntrustedIssuers(String issuer) {
        assertThat(AwgmentJwtValidator.extractTenantFromIssuer(PREFIX, issuer)).isEmpty();
        if (issuer != null) {
            var result = validator.validate(jwt(Map.of("iss", issuer, "aud", List.of(AUDIENCE))));
            assertThat(result.getErrors()).singleElement()
                    .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo("invalid_token"));
        }
    }

    @Test
    void rejectsMissingIssuerAndMissingOrWrongAudience() {
        assertThat(validator.validate(jwt(Map.of("aud", List.of(AUDIENCE)))).hasErrors()).isTrue();
        assertThat(validator.validate(jwt(Map.of("iss", ISSUER))).hasErrors()).isTrue();
        assertThat(validator.validate(jwt(Map.of("iss", ISSUER, "aud", List.of()))).hasErrors()).isTrue();
        assertThat(validator.validate(jwt(Map.of("iss", ISSUER, "aud", List.of("awgment-account-x")))).hasErrors())
                .isTrue();
    }

    @Test
    void audienceCheckFailsClosedOnMissingInput() {
        Jwt token = jwt(Map.of("aud", List.of("")));

        assertThat(AwgmentJwtValidator.hasRequiredAudience(null, AUDIENCE)).isFalse();
        assertThat(AwgmentJwtValidator.hasRequiredAudience(token, null)).isFalse();
        assertThat(AwgmentJwtValidator.hasRequiredAudience(token, "")).isFalse();
    }

    @Test
    void extractsTenantAndToleratesTrailingSlashInConfiguration() {
        assertThat(AwgmentJwtValidator.extractTenantFromIssuer(PREFIX + "/", ISSUER)).contains("acme");
        assertThat(AwgmentJwtValidator.extractTenantFromIssuer(PREFIX + "/auth", PREFIX + "/auth/realms/acme"))
                .contains("acme");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "idp.example.com", "ftp://idp.example.com", "https://", "https://user@idp.example.com",
            "https://idp.example.com?x=1", "https://idp.example.com#x", "https://idp example.com"})
    void rejectsUnsafeIssuerPrefixConfiguration(String prefix) {
        assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentJwtValidator(prefix, AUDIENCE));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsBlankAudienceConfiguration(String audience) {
        assertThatIllegalArgumentException().isThrownBy(() -> new AwgmentJwtValidator(PREFIX, audience));
    }

    @Test
    void readsRolesOfTheTrustedClientOnly() {
        Jwt token = jwt(Map.of(
                "realm_access", Map.of("roles", List.of("realm-admin")),
                "resource_access", Map.of(
                        "awgment-app-client", Map.of("roles", Arrays.asList("editor", "viewer", " ", null, 7)),
                        "third-party", Map.of("roles", List.of("awgment-admin")))));

        var roles = AwgmentJwtValidator.extractClientRoles(token, "awgment-app-client");

        assertThat(roles).containsExactly("editor", "viewer");
        assertThatThrownBy(() -> roles.add("admin")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void malformedRoleClaimsGiveNoRoles() {
        assertThat(AwgmentJwtValidator.extractClientRoles(null, "app")).isEmpty();
        assertThat(AwgmentJwtValidator.extractClientRoles(jwt(Map.of()), null)).isEmpty();
        assertThat(AwgmentJwtValidator.extractClientRoles(jwt(Map.of()), "app")).isEmpty();
        assertThat(rolesOf("admin")).isEmpty();
        assertThat(rolesOf(Map.of())).isEmpty();
        assertThat(rolesOf(Map.of("app", "admin"))).isEmpty();
        assertThat(rolesOf(Map.of("app", Map.of("roles", "admin")))).isEmpty();
    }

    private static Iterable<String> rolesOf(Object resourceAccess) {
        return AwgmentJwtValidator.extractClientRoles(jwt(Map.of("resource_access", resourceAccess)), "app");
    }
}
