package com.techsophy.tsf.commons.acl;

import com.techsophy.tsf.commons.client.AwgmentGatewayClient;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** {@link AclEvaluator} for {@code /accounts/v2/acl}. */
public class AclEvaluatorImpl implements AclEvaluator {

    private static final String EVALUATE = "/accounts/v2/acl/{id}/evaluate";
    private static final String EVALUATE_FOR_SUBJECT = "/accounts/v2/acl/{id}/evaluate-for-subject";
    private static final Pattern ACL_ID = Pattern.compile("[a-zA-Z0-9_-]{1,64}");
    private static final Pattern USER_ID = Pattern.compile("[0-9]{1,19}");

    private final AwgmentGatewayClient gatewayClient;
    private final AwgmentTokenContext tokenContext;

    /**
     * Creates an evaluator.
     *
     * @param gatewayClient the shared HTTP client
     * @param tokenContext  gives the token of the current request
     */
    public AclEvaluatorImpl(AwgmentGatewayClient gatewayClient, AwgmentTokenContext tokenContext) {
        this.gatewayClient = Objects.requireNonNull(gatewayClient, "gatewayClient must not be null");
        this.tokenContext = Objects.requireNonNull(tokenContext, "tokenContext must not be null");
    }

    @Override
    public AclEvaluationResult evaluateAcl(String aclId, Map<String, ?> context) {
        return evaluateAcl(aclId, tokenContext.requireToken(), context);
    }

    @Override
    public AclEvaluationResult evaluateAcl(String aclId, String token, Map<String, ?> context) {
        return post(EVALUATE, aclId, token, Map.of("context", orEmpty(context)));
    }

    @Override
    public AclEvaluationResult evaluateForSubject(String aclId, String subjectUserId, Map<String, ?> context) {
        return evaluateForSubject(aclId, subjectUserId, tokenContext.requireToken(), context);
    }

    @Override
    public AclEvaluationResult evaluateForSubject(
            String aclId, String subjectUserId, String token, Map<String, ?> context) {
        return post(EVALUATE_FOR_SUBJECT, aclId, token,
                Map.of("subjectUserId", requireUserId(subjectUserId), "context", orEmpty(context)));
    }

    private AclEvaluationResult post(String path, String aclId, String token, Map<String, ?> body) {
        if (aclId == null || !ACL_ID.matcher(aclId).matches()) {
            throw new IllegalArgumentException("aclId must match ^[a-zA-Z0-9_-]{1,64}$");
        }
        return gatewayClient.post(path, aclId, token, body, AclEvaluationResult.class, AclEvaluationException::new);
    }

    private static Map<String, ?> orEmpty(Map<String, ?> context) {
        return context == null ? Map.of() : context;
    }

    private static long requireUserId(String userId) {
        if (userId != null && USER_ID.matcher(userId).matches()) {
            try {
                long id = Long.parseLong(userId);
                if (id > 0) {
                    return id;
                }
            } catch (NumberFormatException ex) {
                // Too large for a user ID; rejected below.
            }
        }
        throw new IllegalArgumentException("subjectUserId must be a positive number");
    }
}
