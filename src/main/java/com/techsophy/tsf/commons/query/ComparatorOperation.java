package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/** The field is below or above a number. Limits that are {@code null} do not apply. */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonDeserialize(using = JsonDeserializer.None.class)
public class ComparatorOperation implements FilterOperation {

    private Number lt;
    private Number lte;
    private Number gt;
    private Number gte;

    /** Creates an operation without limits. */
    public ComparatorOperation() {
        // Filled through the setters.
    }

    @Override
    public <T> T getCriteria(String field, QueryBuilder<T> builder) {
        return builder.comparatorQuery(field, this);
    }
}
