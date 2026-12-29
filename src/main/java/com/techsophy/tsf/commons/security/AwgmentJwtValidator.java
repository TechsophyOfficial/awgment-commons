package com.techsophy.tsf.commons.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.net.URI;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Accepts a JWT only if its issuer is a tenant realm of the configured identity provider and its audience includes this
 * service.
 *
 * <p>This validator complements signature and expiry checks, it does not replace them. Spring Boot's resource server
 * adds every {@code OAuth2TokenValidator<Jwt>} bean to its {@code JwtDecoder}.
 */
public class AwgmentJwtValidator implements OAuth2TokenValidator<Jwt> {

    private static final String REALMS_PATH = "/realms/";

    private final String expectedIssuerPrefix;
    private final String requiredAudience;

    /**
     * Creates a validator.
     *
     * @param expectedIssuerPrefix base URL of the identity provider, without {@code /realms/...}
     * @param requiredAudience     value that {@code aud} must contain
     * @throws IllegalArgumentException if either value is blank, or the prefix is not a plain http(s) URL
     */
    public AwgmentJwtValidator(String expectedIssuerPrefix, String requiredAudience) {
        this.expectedIssuerPrefix = requireCleanPrefix(expectedIssuerPrefix);
        if (requiredAudience == null || requiredAudience.isBlank()) {
            throw new IllegalArgumentException("requiredAudience must not be blank");
        }
        this.requiredAudience = requiredAudience;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        boolean tenantIssuer = JwtClaims.text(jwt, JwtClaims.ISSUER)
                .flatMap(issuer -> extractTenantFromIssuer(expectedIssuerPrefix, issuer))
                .isPresent();
        if (!tenantIssuer) {
            return failure("The token issuer is not a trusted tenant realm");
        }
        if (!hasRequiredAudience(jwt, requiredAudience)) {
            return failure("The required audience is missing");
        }
        return OAuth2TokenValidatorResult.success();
    }

    /**
     * Extracts the tenant from an issuer of the exact form {@code <expectedPrefix>/realms/<tenantId>}. The comparison
     * is textual and makes no network call, so look-alike hosts, user-info tricks and extra path segments all fail.
     *
     * @param expectedPrefix base URL of the identity provider
     * @param issuer         the {@code iss} claim; may be {@code null}
     * @return the validated tenant ID, or empty when the issuer is not trusted
     * @throws IllegalArgumentException if {@code expectedPrefix} is not a plain http(s) URL
     */
    public static Optional<String> extractTenantFromIssuer(String expectedPrefix, String issuer) {
        String realmPrefix = requireCleanPrefix(expectedPrefix) + REALMS_PATH;
        if (issuer == null || !issuer.startsWith(realmPrefix)) {
            return Optional.empty();
        }
        return Optional.of(issuer.substring(realmPrefix.length())).filter(TenantIdValidator::isValid);
    }

    /**
     * Tells whether the {@code aud} claim contains the exact audience.
     *
     * @param jwt      the token; may be {@code null}
     * @param audience the required audience
     * @return {@code true} if it is present
     */
    public static boolean hasRequiredAudience(Jwt jwt, String audience) {
        if (jwt == null || audience == null || audience.isBlank()) {
            return false;
        }
        Object claim = jwt.getClaims().get(JwtClaims.AUDIENCE);
        return claim instanceof Collection<?> audiences ? audiences.contains(audience) : audience.equals(claim);
    }

    /**
     * Reads {@code resource_access.<clientId>.roles}. Roles of other clients and realm roles are ignored.
     *
     * @param jwt      the token; may be {@code null}
     * @param clientId the only client to trust
     * @return an immutable set, empty when there are none
     */
    public static Set<String> extractClientRoles(Jwt jwt, String clientId) {
        if (jwt == null || clientId == null
                || !(jwt.getClaims().get(JwtClaims.RESOURCE_ACCESS) instanceof Map<?, ?> resourceAccess)
                || !(resourceAccess.get(clientId) instanceof Map<?, ?> clientAccess)
                || !(clientAccess.get(JwtClaims.ROLES) instanceof Collection<?> values)) {
            return Set.of();
        }
        Set<String> roles = new LinkedHashSet<>();
        for (Object value : values) {
            if (value instanceof String role && !role.isBlank()) {
                roles.add(role);
            }
        }
        return Collections.unmodifiableSet(roles);
    }

    static String requireCleanPrefix(String prefix) {
        String trimmed = prefix == null ? "" : prefix.replaceFirst("/+$", "");
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("expectedIssuerPrefix is not a valid URL", ex);
        }
        boolean http = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
        if (!http || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException(
                    "expectedIssuerPrefix must be an http(s) URL without user info, query or fragment");
        }
        return trimmed;
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}
