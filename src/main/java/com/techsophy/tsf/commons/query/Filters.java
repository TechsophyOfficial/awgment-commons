package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Search conditions sent by a caller.
 *
 * <pre>{@code
 * {
 *   "operations": {"status": {"equals": "OPEN"}, "age": {"gte": 18}},
 *   "groups": [{"operator": "OR", "operations": {"name": {"like": "jan"}, "city": {"in": ["Pune", "Hyderabad"]}}}]
 * }
 * }</pre>
 *
 * <p>Field names are chosen by the caller. Call {@link #validateFields(Set)} before building a query, otherwise the
 * caller can search by any field, for example a password hash. Entries that are {@code null} are ignored.
 */
@Data
public class Filters {

    private static final Pattern SAFE_FIELD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*+(?:\\.[A-Za-z0-9_]++)*+");

    private Map<String, FilterOperation> operations;
    private List<CompositeFilter> groups;

    /** Creates a filter without conditions. */
    public Filters() {
        // Filled through the setters.
    }

    /**
     * Joins all conditions with AND. Without conditions, the builder gets an empty list.
     *
     * @param builder creates the parts of the query
     * @param <T>     the query type
     * @return the query
     */
    public <T> T buildAndQuery(QueryBuilder<T> builder) {
        return builder(builder).andQueries(CompositeFilter.queries(operations, groups, builder));
    }

    /**
     * Joins all conditions with OR. Without conditions, the builder gets an empty list.
     *
     * @param builder creates the parts of the query
     * @param <T>     the query type
     * @return the query
     */
    public <T> T buildOrQuery(QueryBuilder<T> builder) {
        return builder(builder).orQueries(CompositeFilter.queries(operations, groups, builder));
    }

    /**
     * Requires every field, also in nested groups, to be well-formed and allowed.
     *
     * @param allowedFields the exact field names that callers may use
     * @throws IllegalArgumentException if a field is not allowed or {@link #validateFieldPattern()} refuses it
     */
    public void validateFields(Set<String> allowedFields) {
        Objects.requireNonNull(allowedFields, "allowedFields must not be null");
        CompositeFilter.forEachField(operations, groups, field -> {
            requireSafe(field);
            if (!allowedFields.contains(field)) {
                throw new IllegalArgumentException("Filtering by this field is not allowed: " + field);
            }
        });
    }

    /**
     * Requires every field, also in nested groups, to consist of letters, digits and underscores, with single dots
     * between the parts, for example {@code formData.age}. This keeps out names such as {@code $where}, but does not
     * limit which fields can be searched; prefer {@link #validateFields(Set)}.
     *
     * @throws IllegalArgumentException if a field name is unsafe; the message does not repeat it
     */
    public void validateFieldPattern() {
        CompositeFilter.forEachField(operations, groups, Filters::requireSafe);
    }

    /** Refuses misspelled names. Many mappers skip them, which would silently turn a filter into "match everything". */
    @JsonAnySetter
    void rejectUnknownProperty(String name, Object value) {
        throw CompositeFilter.unknownProperty();
    }

    private static void requireSafe(String field) {
        if (field == null || !SAFE_FIELD.matcher(field).matches()) {
            throw new IllegalArgumentException("Unsafe field name in filter");
        }
    }

    private static <T> QueryBuilder<T> builder(QueryBuilder<T> builder) {
        return Objects.requireNonNull(builder, "builder must not be null");
    }
}
