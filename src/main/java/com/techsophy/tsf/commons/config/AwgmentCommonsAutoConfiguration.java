package com.techsophy.tsf.commons.config;

import com.techsophy.tsf.commons.acl.AclEvaluator;
import com.techsophy.tsf.commons.acl.AclEvaluatorImpl;
import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentActiveUserFilter;
import com.techsophy.tsf.commons.security.AwgmentJwtValidator;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import com.techsophy.tsf.commons.security.ServiceAccountPrincipalDetector;
import com.techsophy.tsf.commons.user.AccountProfileClient;
import com.techsophy.tsf.commons.user.AccountProfileClientImpl;
import com.techsophy.tsf.commons.user.UserDetails;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the beans of this library. Every bean steps aside if the application defines its own.
 *
 * <p>The account and ACL clients need {@code awgment.commons.gateway-url}. The JWT validator needs
 * {@code expected-issuer-prefix} and {@code required-audience}; setting only one of them stops the application, so that
 * a half-configured check is noticed. The admission filter is on by default in servlet applications.
 */
@AutoConfiguration
@EnableConfigurationProperties(AwgmentCommonsProperties.class)
public class AwgmentCommonsAutoConfiguration {

    /** Creates the auto-configuration. */
    public AwgmentCommonsAutoConfiguration() {
        // For Spring.
    }

    @Bean
    @ConditionalOnMissingBean
    AwgmentTokenContext awgmentTokenContext(AwgmentCommonsProperties properties) {
        var security = properties.security();
        return new AwgmentTokenContext(security.expectedIssuerPrefix(), security.trustedClientId());
    }

    @Bean
    @ConditionalOnMissingBean
    ServiceAccountPrincipalDetector awgmentServiceAccountPrincipalDetector(AwgmentCommonsProperties properties) {
        return new ServiceAccountPrincipalDetector(properties.security().serviceAccountClients());
    }

    /** Spring Boot adds this bean to the {@code JwtDecoder} that it creates; own decoders have to add it themselves. */
    @Bean
    @ConditionalOnMissingBean
    @Conditional(TokenRulesConfigured.class)
    AwgmentJwtValidator awgmentJwtValidator(AwgmentCommonsProperties properties) {
        var security = properties.security();
        return new AwgmentJwtValidator(security.expectedIssuerPrefix(), security.requiredAudience());
    }

    static class TokenRulesConfigured extends AnyNestedCondition {

        TokenRulesConfigured() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnProperty("awgment.commons.security.expected-issuer-prefix")
        static class IssuerPrefix {
        }

        @ConditionalOnProperty("awgment.commons.security.required-audience")
        static class Audience {
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty("awgment.commons.gateway-url")
    static class ClientConfiguration {

        @Bean
        @ConditionalOnMissingBean
        AwgmentGatewayClient awgmentGatewayClient(AwgmentCommonsProperties properties) {
            return new AwgmentGatewayClient(
                    properties.gatewayUrl(), properties.connectTimeout(), properties.readTimeout());
        }

        @Bean
        @ConditionalOnMissingBean
        AccountProfileClient awgmentAccountProfileClient(
                AwgmentGatewayClient gatewayClient, AwgmentTokenContext tokenContext) {
            return new AccountProfileClientImpl(gatewayClient, tokenContext);
        }

        @Bean
        @ConditionalOnMissingBean
        AclEvaluator awgmentAclEvaluator(AwgmentGatewayClient gatewayClient, AwgmentTokenContext tokenContext) {
            return new AclEvaluatorImpl(gatewayClient, tokenContext);
        }

        @Bean
        @ConditionalOnMissingBean
        UserDetails awgmentUserDetails(AwgmentTokenContext tokenContext, AccountProfileClient profileClient) {
            return new UserDetails(tokenContext, profileClient);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(
            name = "awgment.commons.security.active-user-filter.enabled", havingValue = "true", matchIfMissing = true)
    static class FilterConfiguration {

        @Bean
        @ConditionalOnMissingBean(
                value = AwgmentActiveUserFilter.class, parameterizedContainer = FilterRegistrationBean.class)
        FilterRegistrationBean<AwgmentActiveUserFilter> awgmentActiveUserFilter(
                ServiceAccountPrincipalDetector detector,
                AwgmentCommonsProperties properties,
                @Value("${spring.security.filter.order:-100}") int securityFilterOrder) {
            var filter = new AwgmentActiveUserFilter(
                    detector, properties.security().activeUserFilter().excludedPaths());
            var registration = new FilterRegistrationBean<>(filter);
            // Directly after Spring Security, which has to authenticate the request first.
            registration.setOrder(securityFilterOrder + 1);
            return registration;
        }
    }
}
