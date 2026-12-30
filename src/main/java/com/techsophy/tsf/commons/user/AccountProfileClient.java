package com.techsophy.tsf.commons.user;

import com.techsophy.tsf.commons.client.AccountClientException;

/** Reads user profiles from the account service. */
public interface AccountProfileClient {

    /**
     * Reads the profile of the user who sent the current request.
     *
     * @return the profile
     * @throws SecurityException            if the current request is not authenticated with a JWT
     * @throws UserDetailsNotFoundException if the service has no such user
     * @throws AccountClientException       if the call fails for another reason
     */
    UserProfile getCurrentUser();

    /**
     * Reads the profile of the user that a token belongs to.
     *
     * @param bearerToken the token, without the {@code Bearer} prefix
     * @return the profile
     * @throws IllegalArgumentException     if the token is missing or malformed
     * @throws UserDetailsNotFoundException if the service has no such user
     * @throws AccountClientException       if the call fails for another reason
     */
    UserProfile getCurrentUser(String bearerToken);
}
