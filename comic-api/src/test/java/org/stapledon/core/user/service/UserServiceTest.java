package org.stapledon.core.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.infrastructure.config.ConfigurationFacade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private ConfigurationFacade configurationFacade;

    private final UserConfig stored = new UserConfig();
    private UserService service;

    @BeforeEach
    void setUp() {
        stored.getUsers().put("reader", User.builder()
                .username("reader")
                .displayName("Reader")
                .email("Reader@Example.com")
                .passwordHash(BCrypt.hashpw("old", BCrypt.gensalt(4)))
                .roles(List.of("USER"))
                .build());
        service = new UserService(configurationFacade);
    }

    private static UserRegistrationDto registration(String username, String password) {
        return UserRegistrationDto.builder().username(username).password(password).email("new@example.com").displayName("New").build();
    }

    static Stream<Function<UserService, Optional<User>>> writes() {
        return Stream.of(
                service -> service.registerUser(registration("newcomer", "secret")),
                service -> service.updateUser(User.builder().username("reader").displayName("Changed").build()),
                service -> service.updatePassword("reader", "new"),
                service -> service.revokeTokens("reader"));
    }

    @ParameterizedTest
    @MethodSource("writes")
    void aWriteThatCantBeSavedIsReported(Function<UserService, Optional<User>> write) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(false);

        assertThat(write.apply(service)).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("writes")
    void anUnreadableFileIsNeverOverwritten(Function<UserService, Optional<User>> write) {
        when(configurationFacade.loadUserConfig()).thenThrow(new UncheckedIOException(new IOException("NFS is away")));

        assertThat(write.apply(service)).isEmpty();

        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @Test
    void registersAUser() {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        User created = service.registerUser(registration("newcomer", "secret")).orElseThrow();

        assertThat(stored.getUsers().get("newcomer")).isSameAs(created);
        assertThat(BCrypt.checkpw("secret", created.getPasswordHash())).isTrue();
        assertThat(created.getEmail()).isEqualTo("new@example.com");
        assertThat(created.getDisplayName()).isEqualTo("New");
        assertThat(created.getRoles()).containsExactly("USER");
        assertThat(created.getTokensInvalidatedBefore()).isEqualTo(created.getCreated());
    }

    @ParameterizedTest
    @CsvSource({"reader, new@example.com", "Reader, new@example.com", "newcomer, reader@example.com"})
    void aTakenUsernameOrEmailKeepsItsAccount(String username, String email) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        User before = stored.getUsers().get("reader");

        assertThat(service.registerUser(UserRegistrationDto.builder().username(username).password("secret").email(email).build())).isEmpty();

        assertThat(stored.getUsers()).containsOnly(Map.entry("reader", before));
        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL, secret", "'', secret", "newcomer, NULL", "newcomer, ''"}, nullValues = "NULL")
    void registeringNeedsAUsernameAndAPassword(String username, String password) {
        assertThat(service.registerUser(registration(username, password))).isEmpty();
    }

    @Test
    void signingInRecordsTheTimeEvenWhenItCantBeSaved() {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(false);
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);

        User user = service.authenticateUser("reader", "old").orElseThrow();

        assertThat(user.getLastLogin()).isAfterOrEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({"reader, wrong", "ghost, old"})
    void wrongCredentialsDontSignIn(String username, String password) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);

        assertThat(service.authenticateUser(username, password)).isEmpty();

        assertThat(stored.getUsers().get("reader").getLastLogin()).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = {"reader, ''", "reader, NULL", "NULL, old", "'', old"}, nullValues = "NULL")
    void missingCredentialsDontSignIn(String username, String password) {
        assertThat(service.authenticateUser(username, password)).isEmpty();
    }

    @Test
    void anUpdateChangesOnlyTheFieldsGiven() {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        service.updateUser(User.builder().username("reader").email("changed@example.com").build());
        User user = service.updateUser(User.builder().username("reader").roles(List.of("USER", "ADMIN")).build()).orElseThrow();

        assertThat(user.getDisplayName()).isEqualTo("Reader");
        assertThat(user.getEmail()).isEqualTo("changed@example.com");
        assertThat(user.getRoles()).containsExactly("USER", "ADMIN");
        assertThat(service.isPassword("reader", "old")).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"reader@example.com, false", "READER@example.com, false", "Other@example.com, true"})
    void anUpdateCantTakeAnotherAccountsEmail(String email, boolean taken) {
        stored.getUsers().put("other", User.builder().username("other").email("other@example.com").build());
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        if (!taken) {
            when(configurationFacade.saveUserConfig(stored)).thenReturn(true);
        }

        assertThat(service.isEmailTaken(email, "reader")).isEqualTo(taken);
        assertThat(service.updateUser(User.builder().username("reader").email(email).build()).isEmpty()).isEqualTo(taken);
    }

    @Test
    void anUnknownUserIsNotUpdatedOrDeleted() {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);

        assertThat(service.updateUser(User.builder().username("ghost").displayName("Ghost").build())).isEmpty();
        assertThat(service.updateUser(null)).isEmpty();
        assertThat(service.deleteUser("ghost")).isFalse();

        assertThat(stored.getUsers()).containsOnlyKeys("reader");
        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @Test
    void deletesAUser() {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        assertThat(service.deleteUser("reader")).isTrue();

        assertThat(stored.getUsers()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"reader@example.com, true", "Reader@Example.com, true", "other@example.com, false"})
    void findsAUserByEmailWhateverItsCapitals(String email, boolean found) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);

        assertThat(service.findByEmail(email).isPresent()).isEqualTo(found);
    }

    @Test
    void anUnreadableFileIsNotTakenForAFreeUsername() {
        when(configurationFacade.loadUserConfig()).thenThrow(new UncheckedIOException(new IOException("NFS is away")));

        assertThatThrownBy(() -> service.existsByUsername("reader")).isInstanceOf(UncheckedIOException.class);
    }
}
