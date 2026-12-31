package com.techsophy.tsf.commons.acl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.techsophy.tsf.commons.security.TestTokens.TOKEN_VALUE;
import static com.techsophy.tsf.commons.security.TestTokens.authenticate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@WireMockTest
class AclEvaluatorTest {

    private static final String EVALUATE = "/accounts/v2/acl/101/evaluate";
    private static final String FOR_SUBJECT = "/accounts/v2/acl/101/evaluate-for-subject";
    private static final String RESULT = """
            {
              "id": "101", "name": "orders",
              "read": {"decision": "allow", "effectiveAllowed": true, "additionalDetails": {"scope": "own"}},
              "update": {"decision": "deny", "effectiveAllowed": false},
              "delete": {"decision": "undefined", "effectiveAllowed": false}
            }
            """;

    private AclEvaluator evaluator;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wireMock) {
        Duration timeout = Duration.ofSeconds(10);
        evaluator = new AclEvaluatorImpl(
                new AwgmentGatewayClient(wireMock.getHttpBaseUrl(), timeout, timeout), new AwgmentTokenContext());
    }

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void sendsTheContextOfTheCaller() {
        stubFor(post(EVALUATE).willReturn(okJson(RESULT)));

        var result = evaluator.evaluateAcl("101", "token", Map.of("amount", 5, "tags", List.of("a", "b")));

        assertThat(result.name()).isEqualTo("orders");
        assertThat(result.read().isAllowed()).isTrue();
        assertThat(result.read().additionalDetails()).containsEntry("scope", "own");
        assertThat(result.update().isAllowed()).isFalse();
        assertThat(result.delete().isAllowed()).isFalse();
        verify(postRequestedFor(urlEqualTo(EVALUATE))
                .withHeader("Authorization", equalTo("Bearer token"))
                .withRequestBody(equalToJson("{\"context\":{\"amount\":5,\"tags\":[\"a\",\"b\"]}}")));
    }

    @Test
    void missingContextIsSentAsEmpty() {
        stubFor(post(EVALUATE).willReturn(okJson(RESULT)));

        evaluator.evaluateAcl("101", "token", null);

        verify(postRequestedFor(urlEqualTo(EVALUATE)).withRequestBody(equalToJson("{\"context\":{}}")));
    }

    @Test
    void singlePermissionsUseTheCurrentOrTheGivenToken() {
        stubFor(post(EVALUATE).willReturn(okJson(RESULT)));
        authenticate(Map.of());

        assertThat(evaluator.getRead("101", Map.of()).decision()).isEqualTo("allow");
        assertThat(evaluator.getUpdate("101", Map.of()).decision()).isEqualTo("deny");
        assertThat(evaluator.getDelete("101", Map.of()).decision()).isEqualTo("undefined");
        verify(3, postRequestedFor(urlEqualTo(EVALUATE)).withHeader("Authorization", equalTo("Bearer " + TOKEN_VALUE)));

        assertThat(evaluator.getRead("101", "token", Map.of()).decision()).isEqualTo("allow");
        assertThat(evaluator.getUpdate("101", "token", Map.of()).decision()).isEqualTo("deny");
        assertThat(evaluator.getDelete("101", "token", Map.of()).decision()).isEqualTo("undefined");
        verify(3, postRequestedFor(urlEqualTo(EVALUATE)).withHeader("Authorization", equalTo("Bearer token")));
    }

    @Test
    void evaluatesForASubject() {
        stubFor(post(FOR_SUBJECT).willReturn(okJson(RESULT)));
        authenticate(Map.of());

        assertThat(evaluator.evaluateForSubject("101", "7203948572039485720", Map.of("k", "v")).read().isAllowed())
                .isTrue();
        evaluator.evaluateForSubject("101", "42", "token", null);

        verify(postRequestedFor(urlEqualTo(FOR_SUBJECT))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_VALUE))
                .withRequestBody(equalToJson("{\"subjectUserId\":7203948572039485720,\"context\":{\"k\":\"v\"}}")));
        verify(postRequestedFor(urlEqualTo(FOR_SUBJECT))
                .withHeader("Authorization", equalTo("Bearer token"))
                .withRequestBody(equalToJson("{\"subjectUserId\":42,\"context\":{}}")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "../users/me", "1/../2", "..", "1?x=1", "1#x", "1 2", "1\r\nX: y", "1\n", "%2e%2e",
            "1;x", "\u0661", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void malformedAclIdIsRejectedWithoutARequest(String aclId) {
        assertThatIllegalArgumentException().isThrownBy(() -> evaluator.evaluateAcl(aclId, "token", Map.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> evaluator.evaluateForSubject(aclId, "42", "token", Map.of()));
        verify(0, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "0", "-1", "+1", "1.5", "42x", "42\n", "\u0661", "9223372036854775808",
            "99999999999999999999"})
    void malformedSubjectIsRejectedWithoutARequest(String subject) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> evaluator.evaluateForSubject("101", subject, "token", Map.of()));
        verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void requiresAnAuthenticatedRequestWhenNoTokenIsGiven() {
        assertThatExceptionOfType(SecurityException.class).isThrownBy(() -> evaluator.getRead("101", Map.of()));
        assertThatExceptionOfType(SecurityException.class)
                .isThrownBy(() -> evaluator.evaluateForSubject("101", "42", Map.of()));
    }

    @ParameterizedTest
    @CsvSource({"400, UNTRUSTED_ACL_CONTEXT", "403, ACCESS_DENIED", "404, ACL_NOT_FOUND", "500, INTERNAL_ERROR"})
    void failuresAreAclEvaluationExceptions(int status, String code) {
        var answer = aResponse().withStatus(status).withBody("{\"errorCode\":\"" + code + "\"}");
        stubFor(post(EVALUATE).willReturn(answer));
        stubFor(post(FOR_SUBJECT).willReturn(answer));

        for (var error : new AclEvaluationException[] {
                catchThrowableOfType(() -> evaluator.evaluateAcl("101", "token", Map.of()),
                        AclEvaluationException.class),
                catchThrowableOfType(() -> evaluator.evaluateForSubject("101", "42", "token", Map.of()),
                        AclEvaluationException.class)}) {
            assertThat(error.getErrorCode()).isEqualTo(code);
            assertThat(error.getStatus()).hasValueSatisfying(s -> assertThat(s.value()).isEqualTo(status));
        }
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "allow, true, true", "ALLOW, null, true", "allow, null, true", "allow, false, false",
            "deny, true, false", "undefined, true, false", "null, true, false", "'', true, false",
            "' allow', true, false", "allowed, true, false"})
    void onlyAllowPermitsAccess(String decision, Boolean reported, boolean expected) {
        var result = new AclDecision(decision, reported, null);

        assertThat(result.isAllowed()).isEqualTo(expected);
        assertThat(result.effectiveAllowed()).isEqualTo(expected);
    }

    @Test
    void missingDecisionsDoNotPermitAccess() {
        stubFor(post(EVALUATE).willReturn(okJson("{\"name\":\"orders\",\"read\":null}")));

        var result = evaluator.evaluateAcl("101", "token", Map.of());

        assertThat(List.of(result.read(), result.update(), result.delete()))
                .allSatisfy(decision -> assertThat(decision.isAllowed()).isFalse());
    }

    @Test
    void decisionIsImmutableAndSurvivesJson() throws Exception {
        var decision = new AclDecision("allow", true, Map.of("scope", "own"));
        var mapper = new ObjectMapper();

        assertThat(mapper.readValue(mapper.writeValueAsString(decision), AclDecision.class)).isEqualTo(decision);
        assertThatThrownBy(() -> decision.additionalDetails().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
