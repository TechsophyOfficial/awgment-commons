package com.techsophy.tsf.commons.query;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FiltersTest {

    private final TextQueryBuilder builder = new TextQueryBuilder();
    private final Filters filters = new Filters();

    @Test
    void missingAndEmptyConditionsGiveAnEmptyList() {
        assertThat(filters.buildAndQuery(builder)).isEqualTo("AND[]");
        assertThat(filters.buildOrQuery(builder)).isEqualTo("OR[]");

        filters.setOperations(Map.of());
        filters.setGroups(List.of());

        assertThat(filters.buildAndQuery(builder)).isEqualTo("AND[]");
        assertThat(filters.buildOrQuery(builder)).isEqualTo("OR[]");
    }

    @Test
    void nullEntriesAreIgnored() {
        Map<String, FilterOperation> operations = new LinkedHashMap<>();
        operations.put("ignored", null);
        operations.put("status", equalTo("OPEN"));
        filters.setOperations(operations);
        filters.setGroups(Arrays.asList(null, group(LogicalOperator.OR, "city", equalTo("Pune"))));

        assertThat(filters.buildAndQuery(builder)).isEqualTo("AND[status=OPEN, OR[city=Pune]]");
        assertThat(filters.buildOrQuery(builder)).isEqualTo("OR[status=OPEN, OR[city=Pune]]");
        assertThatCode(() -> filters.validateFields(Set.of("ignored", "status", "city"))).doesNotThrowAnyException();
    }

    @Test
    void conditionsThatTheBuilderLeavesOutAreSkipped() {
        filters.setOperations(Map.of("status", equalTo("OPEN")));
        var skipping = new TextQueryBuilder() {
            @Override
            public String equalsQuery(String key, EqualsOperation operation) {
                return null;
            }
        };

        assertThat(filters.buildAndQuery(skipping)).isEqualTo("AND[]");
    }

    @Test
    void requiresABuilder() {
        assertThatNullPointerException().isThrownBy(() -> filters.buildAndQuery(null)).withMessageContaining("builder");
        assertThatNullPointerException().isThrownBy(() -> filters.buildOrQuery(null)).withMessageContaining("builder");
        var group = group(LogicalOperator.AND, "a", equalTo(1));
        assertThatNullPointerException().isThrownBy(() -> group.buildQuery(null)).withMessageContaining("builder");
    }

    @Test
    void groupsNest() {
        var inner = group(LogicalOperator.AND, "b", equalTo(2));
        var outer = new CompositeFilter(LogicalOperator.OR, Map.of("a", equalTo(1)), List.of(inner));

        assertThat(outer.buildQuery(builder)).isEqualTo("OR[a=1, AND[b=2]]");
    }

    @Test
    void groupsNeedAnOperatorAndACondition() {
        Map<String, FilterOperation> onlyNull = new HashMap<>();
        onlyNull.put("a", null);

        assertThatIllegalArgumentException().isThrownBy(() -> new CompositeFilter(null, Map.of("a", equalTo(1)), null));
        assertThatIllegalArgumentException().isThrownBy(() -> new CompositeFilter(LogicalOperator.OR, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new CompositeFilter(LogicalOperator.OR, onlyNull, null));
    }

    @Test
    void groupsAreImmutable() {
        Map<String, FilterOperation> operations = new HashMap<>(Map.of("a", equalTo(1)));
        List<CompositeFilter> nested = new ArrayList<>(List.of(group(LogicalOperator.AND, "b", equalTo(2))));
        var group = new CompositeFilter(LogicalOperator.OR, operations, nested);
        operations.put("passwordHash", equalTo("x"));
        nested.clear();

        assertThat(group.getOperations()).containsOnlyKeys("a");
        assertThat(group.getGroups()).hasSize(1);
        assertThatThrownBy(() -> group.getOperations().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void allowlistAppliesToEveryLevel() {
        var deepest = group(LogicalOperator.AND, "passwordHash", equalTo("x"));
        filters.setOperations(Map.of("status", equalTo("OPEN")));
        filters.setGroups(List.of(new CompositeFilter(LogicalOperator.OR, null, List.of(deepest))));

        assertThatIllegalArgumentException().isThrownBy(() -> filters.validateFields(Set.of("status")))
                .withMessageContaining("passwordHash");
        assertThatIllegalArgumentException().isThrownBy(() -> filters.validateFields(Set.of()));
        assertThatCode(() -> filters.validateFields(Set.of("status", "passwordHash"))).doesNotThrowAnyException();
        assertThatNullPointerException().isThrownBy(() -> filters.validateFields(null));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "$where", "a.$ne", "..", ".", "a..b", ".a", "a.", "a b", " a", "a\n", "a\u0000",
            "a;b", "a'", "a\"", "a--", "a)", "a/*", "1=1", "caf\u00e9"})
    void unsafeFieldNamesAreRefusedEvenIfAllowed(String field) {
        Map<String, FilterOperation> operations = new HashMap<>();
        operations.put(field, equalTo(1));
        filters.setOperations(operations);
        Set<String> allowed = new HashSet<>();
        allowed.add(field);

        assertThatIllegalArgumentException().isThrownBy(filters::validateFieldPattern)
                .withMessage("Unsafe field name in filter");
        assertThatIllegalArgumentException().isThrownBy(() -> filters.validateFields(allowed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status", "_id", "formData.age", "items.0.name", "created_at"})
    void ordinaryFieldNamesAreAccepted(String field) {
        filters.setOperations(Map.of(field, equalTo(1)));

        assertThatCode(filters::validateFieldPattern).doesNotThrowAnyException();
    }

    private static CompositeFilter group(LogicalOperator operator, String field, FilterOperation operation) {
        return new CompositeFilter(operator, Map.of(field, operation), null);
    }

    private static EqualsOperation equalTo(Object value) {
        var operation = new EqualsOperation();
        operation.setEquals(value);
        return operation;
    }
}
