package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/** The field equals a value. */
@Data
@JsonDeserialize(using = JsonDeserializer.None.class)
public class EqualsOperation implements FilterOperation {

    private Object equals;

    /** Creates an operation without a value. */
    public EqualsOperation() {
        // Filled through the setter.
    }

    @Override
    public <T> T getCriteria(String field, QueryBuilder<T> builder) {
        return builder.equalsQuery(field, this);
    }
}
