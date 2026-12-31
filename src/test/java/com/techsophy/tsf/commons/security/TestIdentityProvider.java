package com.techsophy.tsf.commons.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/** Signs tokens like the identity provider, and gives the settings of a service that trusts them. */
public final class TestIdentityProvider {

    public static final String URL = "https://idp.example.com";
    public static final String AUDIENCE = "orders";
    public static final String SERVICE_CLIENT = "svc-a";

    private static final KeyPair KEYS = newKeys();

    private TestIdentityProvider() {
    }

    /** Settings for a service with the given account service. */
    public static Map<String, String> settings(String gatewayUrl) {
        try {
            Path publicKey = Files.createTempFile("test-key", ".pem");
            publicKey.toFile().deleteOnExit();
            Files.writeString(publicKey, publicKeyPem());
            return Map.of(
                    "spring.security.oauth2.resourceserver.jwt.public-key-location", publicKey.toUri().toString(),
                    "awgment.commons.gateway-url", gatewayUrl,
                    "awgment.commons.security.expected-issuer-prefix", URL,
                    "awgment.commons.security.required-audience", AUDIENCE,
                    "awgment.commons.security.service-account-clients", SERVICE_CLIENT,
                    "awgment.commons.security.active-user-filter.excluded-paths", "/open/**");
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static String publicKeyPem() {
        return "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder().encodeToString(KEYS.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
    }

    /** A valid token of tenant {@code acme}. A claim that is {@code null} is left out. */
    public static String token(Map<String, Object> claims) {
        return token(claims, JWSAlgorithm.RS256, new RSASSASigner(KEYS.getPrivate()));
    }

    public static String token(Map<String, Object> claims, JWSAlgorithm algorithm, JWSSigner signer) {
        var jwt = new SignedJWT(new JWSHeader(algorithm), claims(claims));
        try {
            jwt.sign(signer);
        } catch (com.nimbusds.jose.JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    public static JWTClaimsSet claims(Map<String, Object> claims) {
        Map<String, Object> all = new HashMap<>(Map.of(
                "iss", URL + "/realms/acme", "aud", AUDIENCE, "sub", "subject",
                "exp", Date.from(Instant.now().plusSeconds(300))));
        all.putAll(claims);
        var builder = new JWTClaimsSet.Builder();
        all.forEach(builder::claim);
        return builder.build();
    }

    public static KeyPair newKeys() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
