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
import org.junit.jupiter.params.provider.ValueSource;
import org.mindrot.jbcrypt.BCrypt;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.api.exception.AccountRuleException;
import org.stapledon.infrastructure.config.ConfigurationFacade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
    @CsvSource({
        "reader, new@example.com, That username is taken. Choose another.",
        "Reader, new@example.com, That username is taken. Choose another.",
        "newcomer, reader@example.com, 'That email address already has an account. Sign in, or reset its password.'"
    })
    void aTakenUsernameOrEmailKeepsItsAccount(String username, String email, String problem) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        User before = stored.getUsers().get("reader");

        assertThatThrownBy(() -> service.registerUser(UserRegistrationDto.builder().username(username).password("secret").email(email).build()))
                .isInstanceOf(AccountRuleException.class).hasMessage(problem);

        assertThat(stored.getUsers()).containsOnly(Map.entry("reader", before));
        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @ParameterizedTest
    @CsvSource({
        "newcomer, one@example.com, NEWCOMER, two@example.com, That username is taken",
        "newcomer, one@example.com, latecomer, ONE@example.com, That email address already has an account"
    })
    void theSecondOfTwoRegistrationsAtOnceHearsWhatIsTaken(String username, String email, String otherUsername, String otherEmail, String problem)
            throws Exception {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);
        CyclicBarrier together = new CyclicBarrier(2);

        List<Object> outcomes = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> attempts = executor.invokeAll(List.of(
                    () -> register(together, username, email),
                    () -> register(together, otherUsername, otherEmail)));
            for (Future<Object> attempt : attempts) {
                outcomes.add(attempt.get());
            }
        }

        assertThat(outcomes).filteredOn(User.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(AccountRuleException.class::isInstance).singleElement()
                .satisfies(refused -> assertThat((AccountRuleException) refused).hasMessageStartingWith(problem));
    }

    private Object register(CyclicBarrier together, String username, String email) throws Exception {
        together.await(5, TimeUnit.SECONDS);
        try {
            return service.registerUser(UserRegistrationDto.builder().username(username).password("secret").email(email).build()).orElseThrow();
        } catch (AccountRuleException e) {
            return e;
        }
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
    @ValueSource(strings = {"Reader@Example.com", "reader@example.com", "READER@EXAMPLE.COM"})
    void signsInWithAnEmailAddressWhateverItsCapitals(String email) {
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        assertThat(service.authenticateUser(email, "old")).get().satisfies(user -> {
            assertThat(user.getUsername()).isEqualTo("reader");
            assertThat(user.getLastLogin()).isNotNull();
        });
    }

    @Test
    void anEmailAddressOfTwoAccountsSignsInToNeither() {
        stored.getUsers().put("other", User.builder().username("other").email("reader@example.com").passwordHash(BCrypt.hashpw("others", BCrypt.gensalt(4))).build());
        when(configurationFacade.loadUserConfig()).thenReturn(stored);

        assertThat(service.authenticateUser("reader@example.com", "old")).isEmpty();
        assertThat(service.authenticateUser("reader@example.com", "others")).isEmpty();
        verify(configurationFacade, never()).saveUserConfig(any());
    }

    @Test
    void aUsernameThatIsAnotherAccountsEmailAddressStaysAUsername() {
        stored.getUsers().put("reader@example.com",
                User.builder().username("reader@example.com").passwordHash(BCrypt.hashpw("others", BCrypt.gensalt(4))).build());
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        assertThat(service.authenticateUser("reader@example.com", "old")).isEmpty();
        assertThat(service.authenticateUser("reader@example.com", "others")).get().extracting(User::getUsername).isEqualTo("reader@example.com");
    }

    @Test
    void aPasswordOver72BytesFromBeforeTheLimitStillSignsIn() {
        String password = "Passw0rd" + "é".repeat(40);
        stored.getUsers().get("reader").setPasswordHash(BCrypt.hashpw(password, BCrypt.gensalt(4)));
        when(configurationFacade.loadUserConfig()).thenReturn(stored);
        when(configurationFacade.saveUserConfig(stored)).thenReturn(true);

        assertThat(service.authenticateUser("reader", password)).isPresent();
    }

    @ParameterizedTest
    @CsvSource({"reader, wrong", "ghost, old", "Reader, old", "reader@example.com, wrong", "ghost@example.com, old"})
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
        User update = User.builder().username("reader").email(email).build();
        if (taken) {
            assertThatThrownBy(() -> service.updateUser(update)).isInstanceOf(AccountRuleException.class).hasMessage("That email address already has an account.");
        } else {
            assertThat(service.updateUser(update)).isPresent();
        }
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
