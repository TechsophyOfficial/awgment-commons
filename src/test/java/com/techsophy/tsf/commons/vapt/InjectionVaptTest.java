package com.techsophy.tsf.commons.vapt;

import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.temporaryRedirect;
import static com.techsophy.tsf.commons.security.TestIdentityProvider.token;
import static org.assertj.core.api.Assertions.assertThat;

/** OWASP API7 (SSRF), API8 (misconfiguration) and API10 (unsafe consumption): input that callers control. */
class InjectionVaptTest extends VaptSupport {

    private static final String TOKEN = token(Map.of("awgment_status", "ACTIVE"));

    @Test
    void harmlessInputWorks() throws Exception {
        ACCOUNT_SERVICE.stubFor(WireMock.post("/accounts/v2/acl/7/evaluate")
                .willReturn(okJson("{\"read\":{\"decision\":\"allow\"}}")));
        ACCOUNT_SERVICE.stubFor(WireMock.post("/accounts/v2/acl/7/evaluate-for-subject")
                .willReturn(okJson("{\"read\":{\"decision\":\"deny\"}}")));

        assertThat(get("/acl?id=7", TOKEN).body()).isEqualTo("true");
        assertThat(get("/acl?id=7&subject=42", TOKEN).body()).isEqualTo("false");
        assertThat(post("/search", TOKEN, "{\"operations\":{\"status\":{\"equals\":\"OPEN\"}}}").body())
                .isEqualTo("AND[status=OPEN]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"..%2f..%2fusers%2fme", "..", "7%2f..%2f8", "7%3fadmin=true", "7%23", "7%0d%0aX-Role:%20admin",
            "7%0a", "%252e%252e", "7%00", "7;x", "%40evil.example", "http:%2f%2fevil.example", ""})
    void hostileIdsNeverReachTheAccountService(String id) throws Exception {
        assertThat(get("/acl?id=" + id, TOKEN).status()).isEqualTo(400);
        assertThat(get("/acl?id=7&subject=" + id, TOKEN).status()).isEqualTo(400);

        assertThat(ACCOUNT_SERVICE.getAllServeEvents()).isEmpty();
    }

    @Test
    void redirectsOfTheAccountServiceAreNotFollowed() throws Exception {
        ACCOUNT_SERVICE.stubFor(WireMock.post("/accounts/v2/acl/7/evaluate")
                .willReturn(temporaryRedirect(ACCOUNT_SERVICE.baseUrl() + "/stolen")));

        assertThat(get("/acl?id=7", TOKEN).status()).isEqualTo(502);
        assertThat(ACCOUNT_SERVICE.getAllServeEvents()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"operations\":{\"passwordHash\":{\"like\":\"a\"}}}",
            "{\"operations\":{\"$where\":{\"equals\":\"sleep(9)\"}}}",
            "{\"operations\":{\"status) OR (1=1\":{\"equals\":1}}}",
            "{\"operations\":{\"status..x\":{\"equals\":1}}}",
            "{\"operations\":{\"\":{\"equals\":1}}}",
            "{\"operations\":{\"status\":{\"equals\":{\"$ne\":null}}}}",
            "{\"operations\":{\"status\":{\"in\":[[1]]}}}",
            "{\"operations\":{\"status\":{}}}",
            "{\"operations\":{\"status\":{\"equals\":1,\"equals\":2}}}",
            "{\"operatoins\":{\"status\":{\"equals\":1}}}",
            "{\"groups\":[{\"operator\":\"OR\",\"operations\":{\"passwordHash\":{\"like\":\"a\"}}}]}",
            "{\"groups\":[{\"operator\":\"NOT\",\"operations\":{\"status\":{\"equals\":1}}}]}"})
    void hostileFiltersAreRefused(String filter) throws Exception {
        assertThat(post("/search", TOKEN, filter).status()).isEqualTo(400);
    }

    @Test
    void deeplyNestedFiltersDoNotExhaustTheStack() throws Exception {
        int depth = 5_000;
        String filter = "{\"groups\":[" + "{\"operator\":\"OR\",\"groups\":[".repeat(depth) + "]}".repeat(depth) + "]}";

        assertThat(post("/search", TOKEN, filter).status()).isEqualTo(400);
        assertThat(get("/secret", TOKEN).status()).isEqualTo(200);
    }
}
