package org.stapledon.core.user.service;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What a new account's details must look like. Comics Hub's forms have the same rules (lib/validations/auth.ts); these are the ones that hold for
 * a direct API call. Signing in doesn't apply them, as an existing account may predate them.
 * Each method returns what is wrong with the value, in words for the user, or empty when it's fine.
 */
public final class AccountRules {

    private static final Pattern USERNAME = Pattern.compile("^[a-zA-Z0-9_-]{3,30}$");
    private static final Pattern EMAIL = Pattern.compile(
            "^(?!\\.)(?!.*\\.\\.)[A-Za-z0-9_'+\\-.]*[A-Za-z0-9_+-]@([A-Za-z0-9][A-Za-z0-9\\-]*\\.)+[A-Za-z]{2,}$");
    private static final Pattern PASSWORD_MIX = Pattern.compile("^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9]).*$", Pattern.DOTALL);
    private static final int MAX_EMAIL_LENGTH = 100;
    private static final int MAX_DISPLAY_NAME_LENGTH = 50;
    private static final int MIN_PASSWORD_LENGTH = 8;
    /** BCrypt ignores the rest. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private AccountRules() {
    }

    public static Optional<String> usernameProblem(String username) {
        return username != null && USERNAME.matcher(username).matches()
                ? Optional.empty()
                : Optional.of("Username must be 3 to 30 letters, numbers, underscores or hyphens.");
    }

    public static Optional<String> emailProblem(String email) {
        return email != null && email.length() <= MAX_EMAIL_LENGTH && EMAIL.matcher(email).matches()
                ? Optional.empty()
                : Optional.of("Enter a valid email address of at most 100 characters.");
    }

    /**
     * A display name is optional in the API, so only one that is given is checked.
     */
    public static Optional<String> displayNameProblem(String displayName) {
        return displayName == null || !isOnlySpaces(displayName) && displayName.length() <= MAX_DISPLAY_NAME_LENGTH
                ? Optional.empty()
                : Optional.of("Display name must be 1 to 50 characters, not only spaces.");
    }

    private static boolean isOnlySpaces(String value) {
        // No-break spaces are not whitespace to Java, so String.isBlank accepts them
        return value.codePoints().allMatch(character -> Character.isWhitespace(character) || Character.isSpaceChar(character));
    }

    /**
     * The upper limit is in bytes: a letter with an accent takes two, an emoji four.
     */
    public static Optional<String> passwordProblem(String password) {
        boolean acceptable = password != null && password.length() >= MIN_PASSWORD_LENGTH && password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES
                && PASSWORD_MIX.matcher(password).matches();
        return acceptable
                ? Optional.empty()
                : Optional.of("Password must be 8 to 72 characters (fewer with accents or emoji) with a lowercase letter, an uppercase letter and a number.");
    }
}
