package com.techsophy.tsf.commons.query;

import java.util.List;

/** Writes queries as text, so that tests can compare whole structures. */
public class TextQueryBuilder implements QueryBuilder<String> {

    @Override
    public String equalsQuery(String key, EqualsOperation operation) {
        return key + "=" + operation.getEquals();
    }

    @Override
    public String comparatorQuery(String key, ComparatorOperation operation) {
        return key + " lt" + operation.getLt() + " lte" + operation.getLte()
                + " gt" + operation.getGt() + " gte" + operation.getGte();
    }

    @Override
    public String inQuery(String key, InOperation operation) {
        return key + " in" + operation.getIn();
    }

    @Override
    public String likeQuery(String key, LikeOperation operation) {
        return key + "~" + operation.getLike();
    }

    @Override
    public String orQueries(List<String> queries) {
        return "OR" + queries;
    }

    @Override
    public String andQueries(List<String> queries) {
        return "AND" + queries;
    }
}
