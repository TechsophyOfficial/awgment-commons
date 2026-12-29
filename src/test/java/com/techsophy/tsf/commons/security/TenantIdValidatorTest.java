package com.techsophy.tsf.commons.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TenantIdValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"acme", "ab", "tenant_1", "publicity", "pg1"})
    void acceptsWellFormedIds(String tenantId) {
        assertThat(TenantIdValidator.isValid(tenantId)).isTrue();
        assertThat(TenantIdValidator.validateTenantId(tenantId)).isEqualTo(tenantId);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "public", "master", "platform", "information_schema", "admin", "system", "pg_catalog", "pg_",
            "a", "1acme", "_acme", "Acme", "ACME", "ac-me", "ac me", " acme", "acme\n", "acme\u0000", "ac\u00e9me",
            "acme; DROP SCHEMA public", "acme'--", "../acme", "acme/x"})
    void rejectsReservedAndMalformedIds(String tenantId) {
        assertThat(TenantIdValidator.isValid(tenantId)).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> TenantIdValidator.validateTenantId(tenantId));
    }

    @Test
    void enforcesTheLengthLimit() {
        assertThat(TenantIdValidator.isValid("a".repeat(50))).isTrue();
        assertThat(TenantIdValidator.isValid("a".repeat(51))).isFalse();
    }

    @Test
    void errorMessageDoesNotRepeatTheInput() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TenantIdValidator.validateTenantId("evil\r\ninput"))
                .withMessageNotContaining("evil");
    }
}
