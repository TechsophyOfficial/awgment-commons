package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/** The field equals one of several values. */
@Data
@JsonDeserialize(using = JsonDeserializer.None.class)
public class InOperation implements FilterOperation {

    private List<Object> in;

    /** Creates an operation without values. */
    public InOperation() {
        // Filled through the setter.
    }

    @Override
    public <T> T getCriteria(String field, QueryBuilder<T> builder) {
        return builder.inQuery(field, this);
    }
}
