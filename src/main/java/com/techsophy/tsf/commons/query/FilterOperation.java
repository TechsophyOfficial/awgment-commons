package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * A condition on one field.
 *
 * <p>In JSON it has exactly one kind of operator: {@code equals}, {@code in}, {@code like}, or any of {@code lt},
 * {@code lte}, {@code gt} and {@code gte} together. Empty, unknown and mixed operators are refused. To put different
 * operators on the same field, use a {@link CompositeFilter}.
 */
@JsonDeserialize(using = FilterOperationDeserializer.class)
public interface FilterOperation extends CriteriaTransformer {
}
