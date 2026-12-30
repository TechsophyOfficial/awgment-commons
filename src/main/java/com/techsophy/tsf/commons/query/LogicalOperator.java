package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.annotation.JsonCreator;

/** How the conditions of a {@link CompositeFilter} are joined. */
public enum LogicalOperator {

    /** Every condition must hold. */
    AND,
    /** At least one condition must hold. */
    OR;

    /** Reads the name in any case. Written out because Jackson would also accept a number as the position. */
    @JsonCreator
    static LogicalOperator fromJson(String name) {
        for (LogicalOperator operator : values()) {
            if (operator.name().equalsIgnoreCase(name)) {
                return operator;
            }
        }
        throw new IllegalArgumentException("operator must be AND or OR");
    }
}
