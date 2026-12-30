package com.techsophy.tsf.commons.query;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.DriverManager;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class LikeOperationTest {

    private static final String SPECIAL = "50%_\\.*+?^${}()|[a]!";

    @Test
    void escapesSqlWildcards() {
        assertThat(like("50%_a\\b").escapedLike()).isEqualTo("50\\%\\_a\\\\b");
        assertThat(like("50%_a\\b").escapedSqlLike('\\')).isEqualTo("50\\%\\_a\\\\b");
        assertThat(like("50%_a!b\\").escapedSqlLike('!')).isEqualTo("50!%!_a!!b\\");
        assertThat(like("jan").escapedLike()).isEqualTo("jan");
    }

    /** Runs on a real database: the escaped text finds itself, and wildcards find nothing else. */
    @ParameterizedTest
    @ValueSource(chars = {'\\', '!'})
    void databaseTreatsTheEscapedTextLiterally(char escapeChar) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:");
             var statement = connection.prepareStatement(
                     "SELECT CAST(? AS VARCHAR) LIKE ? ESCAPE '" + escapeChar + "'")) {
            String[][] cases = {{SPECIAL, SPECIAL, "true"}, {"100", "%", "false"}, {"a", "_", "false"},
                    {"a%b", "%", "true"}, {"a\\b", "\\", "true"}, {"ab", "\\", "false"}};
            for (String[] test : cases) {
                statement.setString(1, test[0]);
                statement.setString(2, "%" + like(test[1]).escapedSqlLike(escapeChar) + "%");
                try (var result = statement.executeQuery()) {
                    result.next();
                    assertThat(result.getBoolean(1)).as("%s in %s", test[1], test[0])
                            .isEqualTo(Boolean.parseBoolean(test[2]));
                }
            }
        }
    }

    @Test
    void escapesRegexCharacters() {
        assertThat(like(".*[a]\\").escapedRegexLiteral()).isEqualTo("\\.\\*\\[a\\]\\\\");
        assertThat(Pattern.matches(like(SPECIAL).escapedRegexLiteral(), SPECIAL)).isTrue();
        assertThat(Pattern.matches(like(".*").escapedRegexLiteral(), "anything")).isFalse();
        assertThat(Pattern.matches(like("\\E.*\\Q").escapedRegexLiteral(), "anything")).isFalse();
    }

    @Test
    void needsAText() {
        assertThatIllegalStateException().isThrownBy(() -> new LikeOperation().escapedLike());
        assertThatIllegalStateException().isThrownBy(() -> new LikeOperation().escapedRegexLiteral());
    }

    private static LikeOperation like(String text) {
        var operation = new LikeOperation();
        operation.setLike(text);
        return operation;
    }
}
