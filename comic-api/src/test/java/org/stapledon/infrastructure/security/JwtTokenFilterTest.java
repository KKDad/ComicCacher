package org.stapledon.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.stapledon.api.dto.user.User;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JwtTokenFilterTest {

    private static final String TOKEN = "some_token";
    private static final User USER = User.builder().username("testuser").build();

    @Mock private TokenVerifier tokenVerifier;

    @Mock private JwtUserDetailsService userDetailsService;

    @Mock private HttpServletRequest request;

    @Mock private HttpServletResponse response;

    @Mock private FilterChain filterChain;

    private JwtTokenFilter jwtTokenFilter;

    @BeforeEach
    void setUp() {
        jwtTokenFilter = new JwtTokenFilter(tokenVerifier, userDetailsService);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesWithTheStoredUsersRoles() throws Exception {
        UserDetails stored = org.springframework.security.core.userdetails.User.withUsername("testuser").password("hash").roles("OPERATOR").build();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + TOKEN);
        when(tokenVerifier.verify(TOKEN, TokenType.ACCESS)).thenReturn(Optional.of(USER));
        when(userDetailsService.loadUserByUsername("testuser")).thenReturn(stored);

        jwtTokenFilter.doFilterInternal(request, response, filterChain);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getName()).isEqualTo("testuser");
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_OPERATOR");
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void passesARejectedTokenOnUnauthenticated() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer " + TOKEN);
        when(tokenVerifier.verify(TOKEN, TokenType.ACCESS)).thenReturn(Optional.empty());

        assertPassedOnUnauthenticated();
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void passesARequestOnUnauthenticatedWhenTheCheckFails() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer " + TOKEN);
        when(tokenVerifier.verify(TOKEN, TokenType.ACCESS)).thenThrow(new IllegalStateException("Test exception"));

        assertPassedOnUnauthenticated();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "Basic dXNlcjpwYXNz", "Bearertoken"})
    void ignoresARequestWithoutABearerToken(String header) throws Exception {
        when(request.getHeader("Authorization")).thenReturn(header);

        assertPassedOnUnauthenticated();
        verifyNoInteractions(tokenVerifier, userDetailsService);
    }

    @Test
    void keepsAnEarlierAuthentication() throws Exception {
        Authentication earlier = new TestingAuthenticationToken("promotion", null);
        SecurityContextHolder.getContext().setAuthentication(earlier);

        jwtTokenFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(earlier);
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(tokenVerifier);
    }

    private void assertPassedOnUnauthenticated() throws Exception {
        jwtTokenFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(filterChain).doFilter(request, response);
    }
}
