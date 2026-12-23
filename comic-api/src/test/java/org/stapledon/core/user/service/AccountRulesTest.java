package org.stapledon.core.user.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AccountRulesTest {

    @ParameterizedTest
    @CsvSource({"abc, true", "a_b-9, true", "ab, false", "has space, false", "abcdefghijklmnopqrstuvwxyz12345, false"})
    void username(String value, boolean accepted) {
        assertThat(AccountRules.usernameProblem(value).isEmpty()).isEqualTo(accepted);
    }

    @ParameterizedTest
    @CsvSource({"a@b.co, true", "first.last+tag@example.org, true", "plain, false", "a@b, false", "a..b@example.org, false",
        ".a@example.org, false"})
    void email(String value, boolean accepted) {
        assertThat(AccountRules.emailProblem(value).isEmpty()).isEqualTo(accepted);
    }

    @ParameterizedTest
    @CsvSource({"Passw0rd, true", "Sh0rt, false", "nouppercase1, false", "NOLOWERCASE1, false", "NoNumberHere, false"})
    void password(String value, boolean accepted) {
        assertThat(AccountRules.passwordProblem(value).isEmpty()).isEqualTo(accepted);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void usernameEmailAndPasswordAreRequired(String value) {
        assertThat(AccountRules.usernameProblem(value)).isPresent();
        assertThat(AccountRules.emailProblem(value)).isPresent();
        assertThat(AccountRules.passwordProblem(value)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123456789012345678901234567890123456789012345678901"})
    void displayNameOutOfRangeIsRefused(String value) {
        assertThat(AccountRules.displayNameProblem(value)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "Ada Lovelace"})
    void displayNameInRangeIsAccepted(String value) {
        assertThat(AccountRules.displayNameProblem(value)).isEmpty();
        assertThat(AccountRules.displayNameProblem(null)).isEmpty();
    }
}
