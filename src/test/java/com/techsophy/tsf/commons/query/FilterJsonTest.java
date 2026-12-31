package com.techsophy.tsf.commons.query;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uses the lenient mapper settings of Spring Boot: the filter types must be strict on their own. */
class FilterJsonTest {

    private final ObjectMapper mapper =
            new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"equals\":\"OPEN\"}        | f=OPEN",
            "{\"equals\":\"\"}            | f=",
            "{\"equals\":true}            | f=true",
            "{\"equals\":12345678901234}  | f=12345678901234",
            "{\"in\":[\"31\",32,false]}   | f in[31, 32, false]",
            "{\"like\":\"jan\"}           | f~jan",
            "{\"like\":7}                 | f~7",
            "{\"gte\":18,\"lt\":65.5}     | f lt65.5 ltenull gtnull gte18",
            "{\"lte\":\"5\",\"gt\":null}  | f ltnull lte5 gtnull gtenull"})
    void readsEveryOperator(String json, String expected) throws Exception {
        var filters = mapper.readValue("{\"operations\":{\"f\":" + json + "}}", Filters.class);

        assertThat(filters.buildAndQuery(new TextQueryBuilder())).isEqualTo("AND[" + expected + "]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "[]", "\"secret\"", "5", "[{\"equals\":1}]",
            "{\"secret\":1}", "{\"EQUALS\":1}", "{\"$where\":\"secret\"}",
            "{\"equals\":1,\"secret\":2}", "{\"equals\":1,\"like\":\"a\"}", "{\"in\":[1],\"lt\":5}",
            "{\"equals\":1,\"equals\":2}", "{\"equals\":null,\"equals\":2}",
            "{\"equals\":null}", "{\"equals\":{\"$ne\":null}}", "{\"equals\":{}}", "{\"equals\":[\"secret\"]}",
            "{\"in\":null}", "{\"in\":[]}", "{\"in\":\"secret\"}", "{\"in\":{\"a\":1}}", "{\"in\":[1,null]}",
            "{\"in\":[{\"$gt\":\"\"}]}", "{\"in\":[[1]]}",
            "{\"like\":null}", "{\"like\":\"\"}", "{\"like\":{\"$regex\":\".*\"}}", "{\"like\":[\"a\"]}",
            "{\"lt\":null}", "{\"lt\":\"secret\"}", "{\"lt\":\"\"}", "{\"lt\":\"NaN\"}", "{\"lt\":\"Infinity\"}",
            "{\"lt\":true}", "{\"lt\":{\"$gt\":1}}", "{\"lt\":[1]}"})
    void refusesEmptyUnknownMixedAndStructuredOperators(String json) {
        for (String filter : new String[] {
                "{\"operations\":{\"f\":" + json + "}}",
                "{\"groups\":[{\"operator\":\"OR\",\"operations\":{\"f\":" + json + "}}]}"}) {
            assertThatThrownBy(() -> mapper.readValue(filter, Filters.class))
                    .isInstanceOf(JsonMappingException.class)
                    .satisfies(error -> assertThat(((JsonMappingException) error).getOriginalMessage())
                            .doesNotContain("secret"));
        }
    }

    @Test
    void readsNestedGroups() throws Exception {
        var filters = mapper.readValue("""
                {
                  "operations": {"status": {"equals": "OPEN"}},
                  "groups": [{
                    "operator": "or",
                    "operations": {"name": {"like": "jan"}},
                    "groups": [{"operator": "AND", "operations": {"age": {"in": [1]}, "city": {"equals": "Pune"}}}]
                  }]
                }""", Filters.class);

        assertThat(filters.buildAndQuery(new TextQueryBuilder()))
                .isEqualTo("AND[status=OPEN, OR[name~jan, AND[age in[1], city=Pune]]]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"operation\":{\"f\":{\"equals\":1}}}",
            "{\"operations\":{},\"$where\":\"1\"}",
            "{\"groups\":[{}]}",
            "{\"groups\":[{\"operator\":\"OR\"}]}",
            "{\"groups\":[{\"operator\":\"OR\",\"operations\":{}}]}",
            "{\"groups\":[{\"operations\":{\"f\":{\"equals\":1}}}]}",
            "{\"groups\":[{\"operator\":\"NOT\",\"operations\":{\"f\":{\"equals\":1}}}]}",
            "{\"groups\":[{\"operator\":0,\"operations\":{\"f\":{\"equals\":1}}}]}",
            "{\"groups\":[{\"operator\":\"OR\",\"operations\":{\"f\":{\"equals\":1}},\"typo\":1}]}"})
    void refusesMisspelledAndIncompleteFilters(String json) {
        assertThatThrownBy(() -> mapper.readValue(json, Filters.class)).isInstanceOf(JsonMappingException.class);
    }

    @Test
    void survivesWritingAndReading() throws Exception {
        String json = "{\"operations\":{\"a\":{\"equals\":1},\"b\":{\"in\":[1]},\"c\":{\"like\":\"x\"},"
                + "\"d\":{\"gt\":1}},\"groups\":[{\"operator\":\"OR\",\"operations\":{\"a\":{\"equals\":2}}}]}";
        var filters = mapper.readValue(json, Filters.class);

        assertThat(mapper.readValue(mapper.writeValueAsString(filters), Filters.class)).isEqualTo(filters);
        assertThat(mapper.readValue("{\"equals\":1}", EqualsOperation.class).getEquals()).isEqualTo(1);
    }

    @Test
    void springAnswersARefusedFilterWithBadRequest() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new SearchController()).build();

        mvc.perform(search("{\"operations\":{\"f\":{\"equals\":1}}}"))
                .andExpect(status().isOk()).andExpect(content().string("AND[f=1]"));
        for (String refused : new String[] {"{\"operations\":{\"f\":{}}}", "{\"typo\":1}", "{\"groups\":[{}]}"}) {
            mvc.perform(search(refused)).andExpect(status().isBadRequest());
        }
    }

    private static RequestBuilder search(String json) {
        return post("/search").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @RestController
    static class SearchController {

        @PostMapping("/search")
        String search(@RequestBody Filters filters) {
            return filters.buildAndQuery(new TextQueryBuilder());
        }
    }
}
