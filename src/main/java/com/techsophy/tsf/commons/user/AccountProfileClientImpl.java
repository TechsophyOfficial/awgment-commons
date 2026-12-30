package com.techsophy.tsf.commons.user;

import com.techsophy.tsf.commons.client.AccountClientException;
import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import org.springframework.http.HttpStatusCode;

import java.util.Objects;

/** {@link AccountProfileClient} for {@code GET /accounts/v2/users/me}. */
public class AccountProfileClientImpl implements AccountProfileClient {

    private static final String PATH = "/accounts/v2/users/me";

    private final AwgmentGatewayClient gatewayClient;
    private final AwgmentTokenContext tokenContext;

    /**
     * Creates a client.
     *
     * @param gatewayClient the shared HTTP client
     * @param tokenContext  gives the token of the current request
     */
    public AccountProfileClientImpl(AwgmentGatewayClient gatewayClient, AwgmentTokenContext tokenContext) {
        this.gatewayClient = Objects.requireNonNull(gatewayClient, "gatewayClient must not be null");
        this.tokenContext = Objects.requireNonNull(tokenContext, "tokenContext must not be null");
    }

    @Override
    public UserProfile getCurrentUser() {
        return getCurrentUser(tokenContext.requireToken());
    }

    @Override
    public UserProfile getCurrentUser(String bearerToken) {
        return gatewayClient.get(PATH, bearerToken, UserProfile.class, AccountProfileClientImpl::error);
    }

    private static AccountClientException error(
            HttpStatusCode status, String errorCode, String message, Throwable cause) {
        return status != null && status.value() == 404
                ? new UserDetailsNotFoundException(status, errorCode, message, cause)
                : new AccountClientException(status, errorCode, message, cause);
    }
}
