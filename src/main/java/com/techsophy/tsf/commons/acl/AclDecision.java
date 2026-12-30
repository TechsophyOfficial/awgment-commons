package com.techsophy.tsf.commons.acl;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Decision for one permission. Only {@code allow} permits access; {@code deny}, {@code undefined} and a missing
 * decision do not. If the service sends {@code allow} together with {@code effectiveAllowed: false}, access is denied.
 *
 * @param decision          {@code allow}, {@code deny} or {@code undefined}; may be {@code null}
 * @param effectiveAllowed  whether access is permitted; recomputed as described above, never {@code null}
 * @param additionalDetails further details from the rule, unmodifiable and never {@code null}
 */
public record AclDecision(String decision, Boolean effectiveAllowed, Map<String, Object> additionalDetails) {

    /** Value of {@link #decision()} that permits access. */
    public static final String ALLOW = "allow";
    /** Value of {@link #decision()} when a rule forbids access. */
    public static final String DENY = "deny";
    /** Value of {@link #decision()} when no rule applies. */
    public static final String UNDEFINED = "undefined";

    /** Recomputes the effective result and copies the details. */
    public AclDecision {
        effectiveAllowed = ALLOW.equalsIgnoreCase(decision) && !Boolean.FALSE.equals(effectiveAllowed);
        additionalDetails = additionalDetails == null
                ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(additionalDetails));
    }

    /**
     * Tells whether access is permitted. Same as {@link #effectiveAllowed()}.
     *
     * @return {@code true} only for {@code allow}
     */
    @JsonIgnore
    public boolean isAllowed() {
        return effectiveAllowed;
    }
}
