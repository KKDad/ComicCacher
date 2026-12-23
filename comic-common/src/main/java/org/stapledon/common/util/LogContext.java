package org.stapledon.common.util;

/**
 * MDC keys shared by every module, and helpers for keeping personal data out of logs.
 * <p>
 * The log pattern prints whichever keys are set (see {@code MdcContextConverter} in comic-api), so a support search for {@code req=},
 * {@code user=} or {@code comic=} finds every line of one request, user or comic.
 */
public final class LogContext {

    /** Short id of the HTTP request, echoed to the client in the {@code X-Request-Id} header. */
    public static final String REQUEST_ID = "requestId";

    /** Username of the authenticated caller. */
    public static final String USER = "user";

    /** GraphQL operation name, or "anonymous". */
    public static final String GRAPHQL_OPERATION = "gqlOp";

    /** Name of the comic being downloaded or processed. */
    public static final String COMIC = "comic";

    /** Strip date (ISO) being downloaded or processed. */
    public static final String DATE = "date";

    /** Strip number, for indexed sources. */
    public static final String STRIP = "strip";

    private LogContext() {
        // Constants only
    }

    /**
     * An email address safe to log: first character and domain only ({@code a***@example.com}).
     */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "<none>";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /**
     * What someone typed to sign in, safe to log: a username as it is, an email address masked.
     */
    public static String maskSignInName(String name) {
        return name != null && name.indexOf('@') >= 0 ? maskEmail(name) : name;
    }
}
