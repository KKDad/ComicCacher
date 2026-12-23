package org.stapledon.infrastructure.security;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Marks a request whose token was rejected and logged, so that refusing the request afterwards isn't logged as a second failure.
 */
public final class RejectedCredentials {

    private static final String LOGGED = RejectedCredentials.class.getName() + ".LOGGED";

    private RejectedCredentials() {
    }

    static void markLogged(HttpServletRequest request) {
        request.setAttribute(LOGGED, true);
    }

    static boolean areLogged(HttpServletRequest request) {
        return request.getAttribute(LOGGED) != null;
    }

    /**
     * Whether the current request, if there is one, carried a token whose rejection is logged.
     */
    public static boolean areLogged(RequestAttributes current) {
        return Optional.ofNullable(current)
                .filter(ServletRequestAttributes.class::isInstance)
                .map(attributes -> areLogged(((ServletRequestAttributes) attributes).getRequest()))
                .orElse(false);
    }
}
