package com.techsophy.tsf.commons.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;
import java.util.Set;

/**
 * Reads the identity of the current request from Spring Security's {@link SecurityContextHolder}.
 *
 * <p>Nothing is cached: every call reads the current authentication, so an identity cannot carry over to another
 * request that reuses the same platform or virtual thread. Missing or blank claims, and requests that are
 * unauthenticated or anonymous, give {@link Optional#empty()}.
 */
public class AwgmentTokenContext {

    /** Name of the claim that holds the username. */
    public static final String PREFERRED_USERNAME = "preferred_username";

    private final String expectedIssuerPrefix;
    private final String trustedClientId;

    /** Creates a context that cannot resolve a tenant or trusted-client roles. */
    public AwgmentTokenContext() {
        this(null, null);
    }

    /**
     * Creates a context.
     *
     * @param expectedIssuerPrefix base URL of the identity provider, used by {@link #getTenantId()}; may be
     *                             {@code null}, in which case no tenant is ever resolved
     * @param trustedClientId      client whose roles {@link #getTrustedClientRoles()} returns; may be {@code null},
     *                             in which case it returns no roles
     * @throws IllegalArgumentException if {@code expectedIssuerPrefix} is set but is not a plain http(s) URL
     */
    public AwgmentTokenContext(String expectedIssuerPrefix, String trustedClientId) {
        this.expectedIssuerPrefix =
                expectedIssuerPrefix == null ? null : AwgmentJwtValidator.requireCleanPrefix(expectedIssuerPrefix);
        this.trustedClientId = trustedClientId;
    }

    /**
     * Returns the JWT of the current request.
     *
     * @return the JWT, or empty when the request is not authenticated with one
     */
    public Optional<Jwt> currentJwt() {
        return currentAuthentication().flatMap(AwgmentTokenContext::jwtOf);
    }

    /**
     * Returns the raw bearer token. Never log this value.
     *
     * @return the token value
     */
    public Optional<String> getToken() {
        return currentJwt().map(Jwt::getTokenValue);
    }

    /**
     * Returns the raw bearer token, or fails if there is none. Never log this value.
     *
     * @return the token value
     * @throws SecurityException if the current request is not authenticated with a JWT
     */
    public String requireToken() {
        return getToken().orElseThrow(() -> new SecurityException("The current request has no bearer token"));
    }

    /**
     * Returns the {@code iss} claim.
     *
     * @return the issuer
     */
    public Optional<String> getIssuer() {
        return claim(JwtClaims.ISSUER);
    }

    /**
     * Returns the {@code sub} claim.
     *
     * @return the subject
     */
    public Optional<String> getSubject() {
        return claim("sub");
    }

    /**
     * Returns the {@code preferred_username} claim, or the name of an {@link OAuth2User} principal. This is a display
     * value chosen by the user: never base an authorization decision on it.
     *
     * @return the username
     */
    public Optional<String> getUsername() {
        Optional<String> oauth2Name = currentAuthentication()
                .map(Authentication::getPrincipal)
                .filter(OAuth2User.class::isInstance)
                .map(principal -> ((OAuth2User) principal).getName())
                .filter(name -> !name.isBlank());
        return oauth2Name.or(() -> claim(PREFERRED_USERNAME));
    }

    /**
     * Returns the {@code userId} claim: the user's ID in the account service.
     *
     * @return the user ID
     */
    public Optional<String> getUserId() {
        return claim(JwtClaims.USER_ID);
    }

    /**
     * Returns the tenant named by the issuer, if the issuer matches the configured prefix exactly.
     *
     * @return the validated tenant ID
     */
    public Optional<String> getTenantId() {
        if (expectedIssuerPrefix == null) {
            return Optional.empty();
        }
        return getIssuer().flatMap(issuer -> AwgmentJwtValidator.extractTenantFromIssuer(expectedIssuerPrefix, issuer));
    }

    /**
     * Returns the {@code awgment_status} claim, for example {@code ACTIVE}.
     *
     * @return the status
     */
    public Optional<String> getAwgmentStatus() {
        return claim(JwtClaims.AWGMENT_STATUS);
    }

    /**
     * Returns the roles the token grants for one client. Roles of other clients and realm roles are not included.
     *
     * @param clientId the client to read
     * @return an immutable set, empty when there are none
     */
    public Set<String> getClientRoles(String clientId) {
        return currentJwt().map(jwt -> AwgmentJwtValidator.extractClientRoles(jwt, clientId)).orElse(Set.of());
    }

    /**
     * Returns the roles the token grants for the configured trusted client.
     *
     * @return an immutable set, empty when there are none or no trusted client is configured
     */
    public Set<String> getTrustedClientRoles() {
        return trustedClientId == null ? Set.of() : getClientRoles(trustedClientId);
    }

    static Optional<Jwt> jwtOf(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            return Optional.of(jwtAuthentication.getToken());
        }
        return authentication.getPrincipal() instanceof Jwt jwt ? Optional.of(jwt) : Optional.empty();
    }

    private Optional<String> claim(String name) {
        return currentJwt().flatMap(jwt -> JwtClaims.text(jwt, name));
    }

    private static Optional<Authentication> currentAuthentication() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(Authentication::isAuthenticated)
                .filter(authentication -> !(authentication instanceof AnonymousAuthenticationToken));
    }
}
