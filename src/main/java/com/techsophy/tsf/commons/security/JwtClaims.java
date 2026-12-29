package com.techsophy.tsf.commons.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.net.URL;
import java.util.Optional;

/** Claim names used by Awgment tokens, and null-safe access to them. */
final class JwtClaims {

    static final String ISSUER = "iss";
    static final String AUDIENCE = "aud";
    static final String AUTHORIZED_PARTY = "azp";
    static final String CLIENT_ID = "client_id";
    static final String USER_ID = "userId";
    static final String AWGMENT_STATUS = "awgment_status";
    static final String RESOURCE_ACCESS = "resource_access";
    static final String ROLES = "roles";

    private JwtClaims() {
    }

    /**
     * Returns a scalar claim as text. Missing, blank and structured (list or object) values are all absent, so a
     * missing claim can never turn into the text {@code "null"}.
     */
    static Optional<String> text(Jwt jwt, String claim) {
        if (jwt == null) {
            return Optional.empty();
        }
        Object value = jwt.getClaims().get(claim);
        if (value instanceof String || value instanceof Number || value instanceof URL) {
            return Optional.of(value.toString()).filter(text -> !text.isBlank());
        }
        return Optional.empty();
    }
}
