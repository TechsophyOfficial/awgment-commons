package com.techsophy.tsf.commons.acl;

/**
 * Decisions of an ACL for its three permissions. A permission that the service left out is {@code undefined}, which
 * does not permit access.
 *
 * @param name   name of the ACL
 * @param read   decision for reading
 * @param update decision for updating
 * @param delete decision for deleting
 */
public record AclEvaluationResult(String name, AclDecision read, AclDecision update, AclDecision delete) {

    /** Replaces missing decisions. */
    public AclEvaluationResult {
        read = orUndefined(read);
        update = orUndefined(update);
        delete = orUndefined(delete);
    }

    private static AclDecision orUndefined(AclDecision decision) {
        return decision == null ? new AclDecision(AclDecision.UNDEFINED, false, null) : decision;
    }
}
