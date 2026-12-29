package com.techsophy.tsf.commons.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Recognises service-account tokens by claims that only the identity provider can set.
 *
 * <p>A token is a verified service account only if {@code client_id} and {@code azp} are both non-blank, equal, and in
 * the configured allowlist. Usernames such as {@code service-account-x} are ignored because a user can choose them.
 */
public class ServiceAccountPrincipalDetector {

    private final Set<String> allowedClients;

    /**
     * Creates a detector.
     *
     * @param allowedServiceAccountClients client IDs to accept; an empty collection accepts none
     */
    public ServiceAccountPrincipalDetector(Collection<String> allowedServiceAccountClients) {
        this.allowedClients = Set.copyOf(Objects.requireNonNull(
                allowedServiceAccountClients, "allowedServiceAccountClients must not be null"));
    }

    /**
     * Tells whether the token belongs to an allowlisted service account.
     *
     * @param jwt the token; {@code null} is not a service account
     * @return {@code true} only for a verified service account
     */
    public boolean isVerifiedServiceAccount(Jwt jwt) {
        return verifiedClientId(jwt).isPresent();
    }

    /**
     * Returns the client ID of a verified service account.
     *
     * @param jwt the token; may be {@code null}
     * @return the client ID, or empty when the token is not a verified service account
     */
    public Optional<String> verifiedClientId(Jwt jwt) {
        if (jwt == null
                || !(jwt.getClaims().get(JwtClaims.CLIENT_ID) instanceof String clientId)
                || !(jwt.getClaims().get(JwtClaims.AUTHORIZED_PARTY) instanceof String authorizedParty)) {
            return Optional.empty();
        }
        boolean verified = !clientId.isBlank() && clientId.equals(authorizedParty) && allowedClients.contains(clientId);
        return verified ? Optional.of(clientId) : Optional.empty();
    }
}
