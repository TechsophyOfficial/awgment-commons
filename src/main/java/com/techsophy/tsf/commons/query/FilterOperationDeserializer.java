package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads a {@link FilterOperation} strictly. Jackson's own type deduction can drop operators that it does not expect,
 * which would widen a search without anyone noticing. Error messages never repeat the input.
 */
final class FilterOperationDeserializer extends StdDeserializer<FilterOperation> {

    private static final long serialVersionUID = 1L;
    private static final Set<String> COMPARATORS = Set.of("lt", "lte", "gt", "gte");

    FilterOperationDeserializer() {
        super(FilterOperation.class);
    }

    @Override
    public FilterOperation deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (!parser.isExpectedStartObjectToken()) {
            throw refuse(context, "A filter operation must be a JSON object");
        }
        Map<String, JsonNode> operators = new LinkedHashMap<>();
        for (String name = parser.nextFieldName(); name != null; name = parser.nextFieldName()) {
            parser.nextToken();
            if (operators.put(name, context.readTree(parser)) != null) {
                throw refuse(context, "A filter operation repeats an operator");
            }
        }
        if (operators.isEmpty()) {
            throw refuse(context, "A filter operation needs an operator");
        }
        if (COMPARATORS.containsAll(operators.keySet())) {
            return comparator(operators, context);
        }
        if (operators.size() > 1) {
            throw refuse(context, "A filter operation must have one kind of operator");
        }
        Map.Entry<String, JsonNode> operator = operators.entrySet().iterator().next();
        return switch (operator.getKey()) {
            case "equals" -> equalTo(operator.getValue(), context);
            case "in" -> in(operator.getValue(), context);
            case "like" -> like(operator.getValue(), context);
            default -> throw refuse(context, "Unknown filter operator");
        };
    }

    private static FilterOperation equalTo(JsonNode value, DeserializationContext context) throws IOException {
        EqualsOperation operation = new EqualsOperation();
        operation.setEquals(scalar(value, context));
        return operation;
    }

    private static FilterOperation in(JsonNode value, DeserializationContext context) throws IOException {
        if (!value.isArray() || value.isEmpty()) {
            throw refuse(context, "in needs a list with at least one value");
        }
        List<Object> values = new ArrayList<>();
        for (JsonNode element : value) {
            values.add(scalar(element, context));
        }
        InOperation operation = new InOperation();
        operation.setIn(values);
        return operation;
    }

    private static FilterOperation like(JsonNode value, DeserializationContext context) throws IOException {
        if (!value.isTextual() && !value.isNumber() || value.asText().isEmpty()) {
            throw refuse(context, "like needs a text that is not empty");
        }
        LikeOperation operation = new LikeOperation();
        operation.setLike(value.asText());
        return operation;
    }

    private static FilterOperation comparator(Map<String, JsonNode> operators, DeserializationContext context)
            throws IOException {
        ComparatorOperation operation = new ComparatorOperation();
        operation.setLt(number(operators.get("lt"), context));
        operation.setLte(number(operators.get("lte"), context));
        operation.setGt(number(operators.get("gt"), context));
        operation.setGte(number(operators.get("gte"), context));
        if (operation.equals(new ComparatorOperation())) {
            throw refuse(context, "A comparison needs a value");
        }
        return operation;
    }

    /** Objects are refused because a document database could run them as operators, such as {@code {"$ne": null}}. */
    private static Object scalar(JsonNode value, DeserializationContext context) throws IOException {
        if (value.isNull() || !value.isValueNode()) {
            throw refuse(context, "Filter values must be text, numbers or booleans");
        }
        return context.readTreeAsValue(value, Object.class);
    }

    /** Numbers written as text are accepted, as in version 1. */
    private static Number number(JsonNode value, DeserializationContext context) throws IOException {
        if (value == null || value.isNull()) {
            return null;
        }
        Number number = null;
        if (value.isNumber() || value.isTextual()) {
            try {
                number = context.readTreeAsValue(value, Number.class);
            } catch (JsonMappingException ex) {
                // Not a number; refused below, without the input that Jackson quotes.
            }
        }
        if (number == null || !Double.isFinite(number.doubleValue())) {
            throw refuse(context, "Comparisons need numbers");
        }
        return number;
    }

    private static JsonMappingException refuse(DeserializationContext context, String message) {
        return JsonMappingException.from(context, message);
    }
}
