package com.techsophy.tsf.commons.config;

import com.techsophy.tsf.commons.acl.AclEvaluator;
import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentActiveUserFilter;
import com.techsophy.tsf.commons.security.AwgmentJwtValidator;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import com.techsophy.tsf.commons.security.ServiceAccountPrincipalDetector;
import com.techsophy.tsf.commons.user.AccountProfileClient;
import com.techsophy.tsf.commons.user.UserDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.techsophy.tsf.commons.security.TestTokens.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AwgmentCommonsAutoConfigurationTest {

    private static final String GATEWAY = "awgment.commons.gateway-url=https://gateway.example.com";

    private final AutoConfigurations autoConfiguration = AutoConfigurations.of(AwgmentCommonsAutoConfiguration.class);
    private final WebApplicationContextRunner web = new WebApplicationContextRunner().withConfiguration(autoConfiguration);
    private final ApplicationContextRunner plain = new ApplicationContextRunner().withConfiguration(autoConfiguration);

    @Test
    void isListedForSpringBoot() {
        assertThat(ImportCandidates.load(org.springframework.boot.autoconfigure.AutoConfiguration.class, null))
                .contains(AwgmentCommonsAutoConfiguration.class.getName());
    }

    @Test
    void withoutSettingsOnlyTheSecurityBeansExist() {
        web.run(context -> assertThat(context)
                .hasSingleBean(AwgmentTokenContext.class)
                .hasSingleBean(ServiceAccountPrincipalDetector.class)
                .hasBean("awgmentActiveUserFilter")
                .doesNotHaveBean(AwgmentJwtValidator.class)
                .doesNotHaveBean(AwgmentGatewayClient.class)
                .doesNotHaveBean(AccountProfileClient.class)
                .doesNotHaveBean(AclEvaluator.class)
                .doesNotHaveBean(UserDetails.class));
    }

    @Test
    void gatewayUrlActivatesClientsThatShareOneHttpClient() {
        web.withPropertyValues(GATEWAY).run(context -> {
            assertThat(context).hasSingleBean(AwgmentGatewayClient.class).hasSingleBean(UserDetails.class)
                    .doesNotHaveBean(RestClient.class);
            var shared = context.getBean(AwgmentGatewayClient.class);
            assertThat(gatewayClientOf(context.getBean(AccountProfileClient.class))).isSameAs(shared);
            assertThat(gatewayClientOf(context.getBean(AclEvaluator.class))).isSameAs(shared);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "gateway", "ftp://gateway", "https://user:pw@gateway"})
    void invalidGatewayUrlStopsTheApplication(String url) {
        web.withPropertyValues("awgment.commons.gateway-url=" + url).run(context ->
                assertThat(context).getFailure().rootCause().hasMessageStartingWith("gatewayUrl"));
    }

    @Test
    void invalidTimeoutStopsTheApplication() {
        web.withPropertyValues(GATEWAY, "awgment.commons.read-timeout=0").run(context ->
                assertThat(context).getFailure().rootCause().hasMessageStartingWith("readTimeout"));
    }

    @Test
    void bindsEverySetting() {
        web.withPropertyValues(GATEWAY, "awgment.commons.connect-timeout=1s", "awgment.commons.read-timeout=750ms",
                "awgment.commons.security.service-account-clients=svc-a,svc-b",
                "awgment.commons.security.trusted-client-id=app",
                "awgment.commons.security.expected-issuer-prefix=https://idp.example.com",
                "awgment.commons.security.required-audience=orders",
                "awgment.commons.security.active-user-filter.excluded-paths=/public/**").run(context -> {
                    var properties = context.getBean(AwgmentCommonsProperties.class);
                    assertThat(properties).isEqualTo(new AwgmentCommonsProperties("https://gateway.example.com",
                            Duration.ofSeconds(1), Duration.ofMillis(750),
                            new AwgmentCommonsProperties.Security(List.of("svc-a", "svc-b"), "app",
                                    "https://idp.example.com", "orders",
                                    new AwgmentCommonsProperties.ActiveUserFilter(true, List.of("/public/**")))));
                    var detector = context.getBean(ServiceAccountPrincipalDetector.class);
                    assertThat(detector.isVerifiedServiceAccount(jwt(Map.of("client_id", "svc-b", "azp", "svc-b"))))
                            .isTrue();
                    assertThat(context).hasSingleBean(AwgmentJwtValidator.class);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"expected-issuer-prefix=https://idp.example.com", "required-audience=orders"})
    void halfConfiguredTokenRulesStopTheApplication(String setting) {
        web.withPropertyValues("awgment.commons.security." + setting).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void filterRunsDirectlyAfterSpringSecurity() {
        web.run(context -> assertThat(filterOrder(context.getBean(FilterRegistrationBean.class))).isEqualTo(-99));
        web.withPropertyValues("spring.security.filter.order=5").run(context ->
                assertThat(filterOrder(context.getBean(FilterRegistrationBean.class))).isEqualTo(6));
    }

    @Test
    void filterCanBeSwitchedOffAndNeedsAServletApplication() {
        web.withPropertyValues("awgment.commons.security.active-user-filter.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(FilterRegistrationBean.class));
        plain.withPropertyValues(GATEWAY).run(context -> assertThat(context)
                .doesNotHaveBean(FilterRegistrationBean.class).hasSingleBean(AclEvaluator.class));
    }

    @Test
    void beansOfTheApplicationWin() {
        web.withPropertyValues(GATEWAY).withUserConfiguration(OwnBeans.class).run(context -> {
            assertThat(context).hasSingleBean(AclEvaluator.class).hasSingleBean(AwgmentTokenContext.class)
                    .hasSingleBean(AwgmentActiveUserFilter.class).doesNotHaveBean(FilterRegistrationBean.class);
            assertThat(context.getBean(AclEvaluator.class)).isSameAs(context.getBean("ownEvaluator"));
        });
    }

    private static Object gatewayClientOf(Object client) {
        return ReflectionTestUtils.getField(client, "gatewayClient");
    }

    private static int filterOrder(FilterRegistrationBean<?> registration) {
        return registration.getOrder();
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnBeans {

        @Bean
        AclEvaluator ownEvaluator() {
            return mock(AclEvaluator.class);
        }

        @Bean
        AwgmentTokenContext ownTokenContext() {
            return new AwgmentTokenContext();
        }

        @Bean
        AwgmentActiveUserFilter ownFilter() {
            return new AwgmentActiveUserFilter(new ServiceAccountPrincipalDetector(List.of()), List.of());
        }
    }
}
