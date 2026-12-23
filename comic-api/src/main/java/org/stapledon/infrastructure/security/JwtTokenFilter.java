package org.stapledon.infrastructure.security;

import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.stapledon.api.dto.user.User;
import org.stapledon.common.util.LogContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

/**
 * Authenticates a request by the access token in its {@code Authorization} header, with the roles of the stored user.
 * A request without an accepted token goes on unauthenticated.
 */
@Slf4j
@ToString
@Component
@RequiredArgsConstructor
public class JwtTokenFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final TokenVerifier tokenVerifier;
    private final JwtUserDetailsService userDetailsService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        // PromotionTokenFilter runs first and may have authenticated the request already
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                parseJwt(request).ifPresent(jwt -> tokenVerifier.verify(jwt, TokenType.ACCESS)
                        .ifPresentOrElse(user -> authenticate(user, request), () -> RejectedCredentials.markLogged(request)));
            } catch (Exception e) {
                log.error("Cannot set user authentication on {} {}", request.getMethod(), request.getRequestURI(), e);
                RejectedCredentials.markLogged(request);
            }
        }

        filterChain.doFilter(request, response);
    }

    private void authenticate(User user, HttpServletRequest request) {
        UserDetails userDetails = userDetailsService.loadUserByUsername(user.getUsername());
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        MDC.put(LogContext.USER, user.getUsername());
        log.debug("Authenticated user {} with {}", user.getUsername(), userDetails.getAuthorities());
    }

    // Never log the header itself: it can carry Basic credentials
    private static Optional<String> parseJwt(HttpServletRequest request) {
        return Optional.ofNullable(request.getHeader("Authorization"))
                .filter(header -> header.startsWith(BEARER_PREFIX))
                .map(header -> header.substring(BEARER_PREFIX.length()));
    }
}
