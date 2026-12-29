package com.techsophy.tsf.commons.security;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates tenant identifiers. They end up in database schema names, so the rules match those of the account service:
 * {@code ^[a-z][a-z0-9_]{1,49}$}, and no reserved name.
 */
public final class TenantIdValidator {

    private static final Pattern TENANT_ID = Pattern.compile("[a-z][a-z0-9_]{1,49}");
    private static final String RESERVED_PREFIX = "pg_";
    private static final Set<String> RESERVED =
            Set.of("public", "master", "platform", "information_schema", "admin", "system");

    private TenantIdValidator() {
    }

    /**
     * Tells whether a tenant ID is well-formed and not reserved.
     *
     * @param tenantId the ID to check; {@code null} is invalid
     * @return {@code true} if the ID is safe to use
     */
    public static boolean isValid(String tenantId) {
        return tenantId != null
                && TENANT_ID.matcher(tenantId).matches()
                && !RESERVED.contains(tenantId)
                && !tenantId.startsWith(RESERVED_PREFIX);
    }

    /**
     * Requires a valid tenant ID.
     *
     * @param tenantId the ID to check
     * @return the same ID
     * @throws IllegalArgumentException if the ID is malformed or reserved; the message does not repeat the input
     */
    public static String validateTenantId(String tenantId) {
        if (!isValid(tenantId)) {
            throw new IllegalArgumentException(
                    "Tenant identifier is reserved or does not match ^[a-z][a-z0-9_]{1,49}$");
        }
        return tenantId;
    }
}
