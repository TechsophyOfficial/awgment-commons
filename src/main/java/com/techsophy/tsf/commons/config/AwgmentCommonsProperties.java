package com.techsophy.tsf.commons.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings of this library, under {@code awgment.commons}.
 *
 * @param gatewayUrl     base URL of the gateway; the account and ACL clients exist only if it is set
 * @param connectTimeout longest wait for a connection to the gateway
 * @param readTimeout    longest wait for the start of an answer, and then again for the rest of it
 * @param security       token and admission settings
 */
@ConfigurationProperties("awgment.commons")
public record AwgmentCommonsProperties(
        String gatewayUrl,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("5s") Duration readTimeout,
        @DefaultValue Security security) {

    /**
     * Token and admission settings.
     *
     * @param serviceAccountClients client IDs that are accepted as service accounts
     * @param trustedClientId       client whose roles are read from the token
     * @param expectedIssuerPrefix  base URL of the identity provider, without {@code /realms/...}
     * @param requiredAudience      audience that every token must contain; needs {@code expectedIssuerPrefix} too
     * @param activeUserFilter      settings of the admission filter
     */
    public record Security(
            @DefaultValue List<String> serviceAccountClients,
            String trustedClientId,
            String expectedIssuerPrefix,
            String requiredAudience,
            @DefaultValue ActiveUserFilter activeUserFilter) {
    }

    /**
     * Settings of the filter that admits only active users.
     *
     * @param enabled       whether the filter is registered
     * @param excludedPaths path patterns that skip the check, for example {@code /actuator/health/**}
     */
    public record ActiveUserFilter(@DefaultValue("true") boolean enabled, @DefaultValue List<String> excludedPaths) {
    }
}
