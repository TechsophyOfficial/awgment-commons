package com.techsophy.tsf.commons.user;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Profile of a user, as returned by {@code GET /accounts/v2/users/me}.
 *
 * <p>The maps and lists are unmodifiable copies and never {@code null}. Other fields are {@code null} if the service
 * left them out. Enumerated values are kept as text, so a value added by the service later does not break the client.
 *
 * @param id                     user ID; text, because it can exceed what JavaScript numbers hold exactly
 * @param keycloakSub            subject in the identity provider
 * @param userName               login name
 * @param emailId                email address
 * @param firstName              first name
 * @param lastName               last name
 * @param mobileNumber           mobile number
 * @param department             department
 * @param locale                 language tag
 * @param timezone               time zone ID
 * @param selfServicePreferences preferences that the user can change
 * @param attributes             further attributes
 * @param identitySource         where the user signs in, for example {@code EXTERNAL_IDP}
 * @param idpAlias               alias of the external identity provider
 * @param provisioningMode       how the account was created
 * @param status                 account status, for example {@code ACTIVE}
 * @param desiredRoles           roles assigned in the account service
 * @param desiredGroups          groups assigned in the account service
 * @param syncStatus             state of the synchronisation with the identity provider
 * @param version                version for optimistic locking
 * @param createdAt              time of creation
 * @param updatedAt              time of the last change
 */
public record UserProfile(
        String id,
        String keycloakSub,
        String userName,
        String emailId,
        String firstName,
        String lastName,
        String mobileNumber,
        String department,
        String locale,
        String timezone,
        Map<String, Object> selfServicePreferences,
        Map<String, Object> attributes,
        String identitySource,
        String idpAlias,
        String provisioningMode,
        String status,
        List<String> desiredRoles,
        List<String> desiredGroups,
        String syncStatus,
        Long version,
        Instant createdAt,
        Instant updatedAt) {

    /** Copies the maps and lists. */
    public UserProfile {
        selfServicePreferences = copy(selfServicePreferences);
        attributes = copy(attributes);
        desiredRoles = copy(desiredRoles);
        desiredGroups = copy(desiredGroups);
    }

    /** Leaves out personal data, so that logging a profile does not leak it. */
    @Override
    public String toString() {
        return "UserProfile[id=" + id + ", status=" + status + ", version=" + version + "]";
    }

    private static Map<String, Object> copy(Map<String, Object> source) {
        return source == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static List<String> copy(List<String> source) {
        return source == null ? List.of() : source.stream().filter(Objects::nonNull).toList();
    }
}
