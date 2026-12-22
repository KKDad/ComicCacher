package org.stapledon.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mindrot.jbcrypt.BCrypt;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.GsonUtils;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/**
 * How the real UserConfigWriter changes passwords and revokes tokens.
 */
@ExtendWith(MockitoExtension.class)
class UserConfigWriterTokenRevocationTest {

    @Mock private ConfigurationFacade configurationFacade;

    private final UserConfig stored = new UserConfig();
    private UserConfigWriter writer;

    @BeforeEach
    void setUp() {
        stored.getUsers().put("reader", User.builder().username("reader").passwordHash(BCrypt.hashpw("old", BCrypt.gensalt(4))).build());
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        writer = new UserConfigWriter(GsonUtils.createGson(), CacheProperties.builder().build(), configurationFacade);
    }

    static Stream<BiFunction<UserConfigWriter, String, Optional<User>>> changes() {
        return Stream.of(UserConfigWriter::revokeTokens, (writer, username) -> writer.updatePassword(username, "new"));
    }

    @ParameterizedTest
    @MethodSource("changes")
    void revokesTheStoredUsersTokensAndSaves(BiFunction<UserConfigWriter, String, Optional<User>> change) {
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);

        assertThat(change.apply(writer, "reader")).isPresent();

        assertThat(stored.getUsers().get("reader").getTokensInvalidatedBefore()).isAfterOrEqualTo(before);
        verify(configurationFacade).saveUserConfig(stored);
    }

    @ParameterizedTest
    @MethodSource("changes")
    void reportsAFailedSave(BiFunction<UserConfigWriter, String, Optional<User>> change) {
        when(configurationFacade.saveUserConfig(stored)).thenReturn(false);

        assertThat(change.apply(writer, "reader")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("changes")
    void ignoresAnUnknownUser(BiFunction<UserConfigWriter, String, Optional<User>> change) {
        assertThat(change.apply(writer, "ghost")).isEmpty();
        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @Test
    void updatePasswordReplacesThePassword() {
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        writer.updatePassword("reader", "new");

        assertThat(writer.isPassword("reader", "new")).isTrue();
        assertThat(writer.isPassword("reader", "old")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"reader, old, true", "reader, wrong, false", "reader, '', false", "ghost, old, false"})
    void isPasswordChecksTheStoredHash(String username, String password, boolean expected) {
        assertThat(writer.isPassword(username, password)).isEqualTo(expected);
    }
}
