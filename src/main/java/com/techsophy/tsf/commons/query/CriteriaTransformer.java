package com.techsophy.tsf.commons.query;

/** Turns a condition into a query. */
public interface CriteriaTransformer {

    /**
     * Builds the query for one field.
     *
     * @param field   name of the field
     * @param builder creates the query
     * @param <T>     the query type
     * @return the query, or {@code null} to leave the condition out
     */
    <T> T getCriteria(String field, QueryBuilder<T> builder);
}
