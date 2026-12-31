package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/**
 * The field contains a text.
 *
 * <p>{@code getLike()} returns the text as the caller sent it. Use one of the {@code escaped} methods to put it into a
 * pattern, so that the caller's wildcards count as ordinary characters. Then bind the pattern as a parameter; escaping
 * does not make it safe to concatenate into a query.
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonDeserialize(using = JsonDeserializer.None.class)
public class LikeOperation implements FilterOperation {

    private static final String REGEX_SPECIAL = "\\.[]{}()*+?^$|";

    private String like;

    /** Creates an operation without a text. */
    public LikeOperation() {
        // Filled through the setter.
    }

    @Override
    public <T> T getCriteria(String field, QueryBuilder<T> builder) {
        return builder.likeQuery(field, this);
    }

    /**
     * Escapes the text for SQL {@code LIKE} with a backslash. Same as {@code escapedSqlLike('\\')}.
     *
     * @return the escaped text
     */
    public String escapedLike() {
        return escapedSqlLike('\\');
    }

    /**
     * Escapes {@code %}, {@code _} and the escape character for SQL {@code LIKE}. The query has to name the same
     * character, for example {@code name LIKE ? ESCAPE '!'}. SQL Server also treats {@code [} as a wildcard, which is
     * not escaped here.
     *
     * @param escapeChar the escape character
     * @return the escaped text
     * @throws IllegalStateException if there is no text
     */
    public String escapedSqlLike(char escapeChar) {
        return escape("%_" + escapeChar, escapeChar);
    }

    /**
     * Escapes the characters that have a special meaning in regular expressions, outside of character classes.
     *
     * @return the escaped text
     * @throws IllegalStateException if there is no text
     */
    public String escapedRegexLiteral() {
        return escape(REGEX_SPECIAL, '\\');
    }

    private String escape(String special, char escapeChar) {
        if (like == null) {
            throw new IllegalStateException("The operation has no text");
        }
        StringBuilder escaped = new StringBuilder(like.length() + 8);
        for (char c : like.toCharArray()) {
            if (special.indexOf(c) >= 0) {
                escaped.append(escapeChar);
            }
            escaped.append(c);
        }
        return escaped.toString();
    }
}
