package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A group of conditions joined with AND or OR. Groups can contain further groups. Immutable.
 *
 * <pre>{@code
 * {"operator": "OR", "operations": {"status": {"equals": "OPEN"}}, "groups": [ ... ]}
 * }</pre>
 */
@Getter
@EqualsAndHashCode
@ToString
public final class CompositeFilter {

    private final LogicalOperator operator;
    private final Map<String, FilterOperation> operations;
    private final List<CompositeFilter> groups;

    /**
     * Creates a group. {@code null} entries are left out.
     *
     * @param operator   how the conditions are joined
     * @param operations conditions by field name; may be {@code null}
     * @param groups     nested groups; may be {@code null}
     * @throws IllegalArgumentException if there is no operator or no condition
     */
    @JsonCreator
    public CompositeFilter(
            @JsonProperty("operator") LogicalOperator operator,
            @JsonProperty("operations") Map<String, FilterOperation> operations,
            @JsonProperty("groups") List<CompositeFilter> groups) {
        if (operator == null) {
            throw new IllegalArgumentException("A group needs an operator");
        }
        Map<String, FilterOperation> conditions = new LinkedHashMap<>();
        if (operations != null) {
            operations.forEach((field, operation) -> {
                if (operation != null) {
                    conditions.put(field, operation);
                }
            });
        }
        this.operator = operator;
        this.operations = Collections.unmodifiableMap(conditions);
        this.groups = groups == null ? List.of() : groups.stream().filter(Objects::nonNull).toList();
        if (this.operations.isEmpty() && this.groups.isEmpty()) {
            throw new IllegalArgumentException("A group needs at least one condition");
        }
    }

    /**
     * Builds the query for this group.
     *
     * @param builder creates the parts of the query
     * @param <T>     the query type
     * @return the query
     */
    public <T> T buildQuery(QueryBuilder<T> builder) {
        List<T> queries = queries(operations, groups, builder);
        return operator == LogicalOperator.AND ? builder.andQueries(queries) : builder.orQueries(queries);
    }

    @JsonAnySetter
    void rejectUnknownProperty(String name, Object value) {
        throw unknownProperty();
    }

    static IllegalArgumentException unknownProperty() {
        return new IllegalArgumentException("Unknown property in filter");
    }

    static <T> List<T> queries(
            Map<String, FilterOperation> operations, List<CompositeFilter> groups, QueryBuilder<T> builder) {
        Objects.requireNonNull(builder, "builder must not be null");
        Stream<T> fromOperations = operations == null ? Stream.empty() : operations.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .map(entry -> entry.getValue().getCriteria(entry.getKey(), builder));
        Stream<T> fromGroups = groups == null ? Stream.empty() : groups.stream()
                .filter(Objects::nonNull)
                .map(group -> group.buildQuery(builder));
        return Stream.concat(fromOperations, fromGroups).filter(Objects::nonNull).collect(Collectors.toList());
    }

    static void forEachField(
            Map<String, FilterOperation> operations, List<CompositeFilter> groups, Consumer<String> check) {
        if (operations != null) {
            operations.keySet().forEach(check);
        }
        if (groups != null) {
            groups.stream().filter(Objects::nonNull)
                    .forEach(group -> forEachField(group.operations, group.groups, check));
        }
    }
}
