package com.techsophy.tsf.commons.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.Map;

public final class TestTokens {

    public static final String TOKEN_VALUE = "test-token";

    private TestTokens() {
    }

    public static Jwt jwt(Map<String, Object> claims) {
        return Jwt.withTokenValue(TOKEN_VALUE)
                .header("alg", "none")
                .claim("jti", "token-id")
                .claims(target -> target.putAll(claims))
                .build();
    }

    public static void authenticate(Map<String, Object> claims) {
        authenticate(new JwtAuthenticationToken(jwt(claims), List.of()));
    }

    public static void authenticate(Authentication authentication) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
