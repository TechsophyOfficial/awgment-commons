package com.techsophy.tsf.commons.acl;

import java.util.Map;

/**
 * Evaluates ACLs in the account service.
 *
 * <p>The service accepts a non-empty {@code context} only from trusted service accounts and answers others with
 * {@code 400 UNTRUSTED_ACL_CONTEXT}. With a user's token, pass an empty map or {@code null}.
 *
 * <p>All methods throw {@link IllegalArgumentException} for a malformed ID or token before any request is sent, and
 * {@link AclEvaluationException} if the evaluation fails. Methods without a token use that of the current request, and
 * throw {@link SecurityException} if it has none.
 */
public interface AclEvaluator {

    /**
     * Evaluates an ACL for the caller, using the token of the current request.
     *
     * @param aclId   ID of the ACL
     * @param context values for the rules; {@code null} means none
     * @return the decisions
     */
    AclEvaluationResult evaluateAcl(String aclId, Map<String, ?> context);

    /**
     * Evaluates an ACL for the owner of a token.
     *
     * @param aclId   ID of the ACL
     * @param token   bearer token, without the {@code Bearer} prefix
     * @param context values for the rules; {@code null} means none
     * @return the decisions
     */
    AclEvaluationResult evaluateAcl(String aclId, String token, Map<String, ?> context);

    /**
     * Evaluates an ACL on behalf of a user, using the token of the current request. The caller needs the authority
     * {@code awgment-acl-evaluate-delegated}.
     *
     * @param aclId         ID of the ACL
     * @param subjectUserId numeric ID of the user
     * @param context       values for the rules; {@code null} means none
     * @return the decisions
     */
    AclEvaluationResult evaluateForSubject(String aclId, String subjectUserId, Map<String, ?> context);

    /**
     * Evaluates an ACL on behalf of a user. The token's owner needs the authority
     * {@code awgment-acl-evaluate-delegated}.
     *
     * @param aclId         ID of the ACL
     * @param subjectUserId numeric ID of the user
     * @param token         bearer token of the calling service, without the {@code Bearer} prefix
     * @param context       values for the rules; {@code null} means none
     * @return the decisions
     */
    AclEvaluationResult evaluateForSubject(String aclId, String subjectUserId, String token, Map<String, ?> context);

    /**
     * Returns the decision for reading. Each call sends a request; use {@link #evaluateAcl(String, Map)} for several
     * permissions.
     *
     * @param aclId   ID of the ACL
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getRead(String aclId, Map<String, ?> context) {
        return evaluateAcl(aclId, context).read();
    }

    /**
     * Returns the decision for reading.
     *
     * @param aclId   ID of the ACL
     * @param token   bearer token
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getRead(String aclId, String token, Map<String, ?> context) {
        return evaluateAcl(aclId, token, context).read();
    }

    /**
     * Returns the decision for updating.
     *
     * @param aclId   ID of the ACL
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getUpdate(String aclId, Map<String, ?> context) {
        return evaluateAcl(aclId, context).update();
    }

    /**
     * Returns the decision for updating.
     *
     * @param aclId   ID of the ACL
     * @param token   bearer token
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getUpdate(String aclId, String token, Map<String, ?> context) {
        return evaluateAcl(aclId, token, context).update();
    }

    /**
     * Returns the decision for deleting.
     *
     * @param aclId   ID of the ACL
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getDelete(String aclId, Map<String, ?> context) {
        return evaluateAcl(aclId, context).delete();
    }

    /**
     * Returns the decision for deleting.
     *
     * @param aclId   ID of the ACL
     * @param token   bearer token
     * @param context values for the rules; {@code null} means none
     * @return the decision
     */
    default AclDecision getDelete(String aclId, String token, Map<String, ?> context) {
        return evaluateAcl(aclId, token, context).delete();
    }
}
