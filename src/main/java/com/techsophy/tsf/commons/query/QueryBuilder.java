package com.techsophy.tsf.commons.query;

import java.util.List;

/**
 * Creates queries for one database or search engine. Implementations must bind values as parameters.
 *
 * @param <T> the query type
 */
public interface QueryBuilder<T> {

    /**
     * Creates a query for equality.
     *
     * @param key       name of the field
     * @param operation the condition
     * @return the query, or {@code null} to leave the condition out
     */
    T equalsQuery(String key, EqualsOperation operation);

    /**
     * Creates a query for a numeric range.
     *
     * @param key       name of the field
     * @param operation the condition
     * @return the query, or {@code null} to leave the condition out
     */
    T comparatorQuery(String key, ComparatorOperation operation);

    /**
     * Creates a query for a list of values.
     *
     * @param key       name of the field
     * @param operation the condition
     * @return the query, or {@code null} to leave the condition out
     */
    T inQuery(String key, InOperation operation);

    /**
     * Creates a query for contained text.
     *
     * @param key       name of the field
     * @param operation the condition
     * @return the query, or {@code null} to leave the condition out
     */
    T likeQuery(String key, LikeOperation operation);

    /**
     * Joins queries with OR.
     *
     * @param queries the queries; empty when a filter has no conditions
     * @return the query
     */
    T orQueries(List<T> queries);

    /**
     * Joins queries with AND.
     *
     * @param queries the queries; empty when a filter has no conditions
     * @return the query
     */
    T andQueries(List<T> queries);
}
