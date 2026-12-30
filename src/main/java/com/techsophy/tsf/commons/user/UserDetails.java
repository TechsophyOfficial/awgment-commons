package com.techsophy.tsf.commons.user;

import com.techsophy.tsf.commons.security.AwgmentTokenContext;

import java.util.Objects;
import java.util.Optional;

/**
 * Bridge for code written against version 1. New code should use {@link AwgmentTokenContext} for token values and
 * {@link AccountProfileClient} for the profile.
 */
public class UserDetails {

    private final AwgmentTokenContext tokenContext;
    private final AccountProfileClient profileClient;

    /**
     * Creates the bridge.
     *
     * @param tokenContext  reads the current token
     * @param profileClient reads the profile
     */
    public UserDetails(AwgmentTokenContext tokenContext, AccountProfileClient profileClient) {
        this.tokenContext = Objects.requireNonNull(tokenContext, "tokenContext must not be null");
        this.profileClient = Objects.requireNonNull(profileClient, "profileClient must not be null");
    }

    /**
     * Returns the issuer of the current token.
     *
     * @return the {@code iss} claim
     */
    public Optional<String> getIssuer() {
        return tokenContext.getIssuer();
    }

    /**
     * Returns the current token. Never log this value.
     *
     * @return the token value
     */
    public Optional<String> getToken() {
        return tokenContext.getToken();
    }

    /**
     * Returns the username of the current token.
     *
     * @return the username
     */
    public Optional<String> getTokenUsername() {
        return tokenContext.getUsername();
    }

    /**
     * Returns the user ID of the current token.
     *
     * @return the {@code userId} claim
     */
    public Optional<String> getUserId() {
        return tokenContext.getUserId();
    }

    /**
     * Reads the current user's profile from the account service.
     *
     * @return the profile
     * @see AccountProfileClient#getCurrentUser()
     */
    public UserProfile getUserProfile() {
        return profileClient.getCurrentUser();
    }
}
