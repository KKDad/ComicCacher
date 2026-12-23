package org.stapledon.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.stapledon.AbstractIntegrationTest;
import org.stapledon.engine.promotion.DevInstance;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.google.gson.Gson;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * A refused request logs one warning, on one line, without the credentials it came with.
 */
class RefusedRequestLogIT extends AbstractIntegrationTest {

    private static final String MANIFEST = "/api/v1/promotion/manifest";
    private static final String PROMOTION_TOKEN = "integration-promotion-token";
    /** Its header isn't JSON, and has a line break that the parser's message would quote. */
    private static final String MALFORMED = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\n sekret".getBytes(StandardCharsets.UTF_8)) + ".e30.c2ln";

    private final Logger logger = (Logger) LoggerFactory.getLogger("org.stapledon");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void capture() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void release() {
        logger.detachAppender(appender);
    }

    @Test
    void aWrongPromotionToken() throws Exception {
        mockMvc.perform(get(MANIFEST).header(DevInstance.TOKEN_HEADER, "sekret")).andExpect(status().isUnauthorized());

        assertOneWarning("Promotion token rejected on GET " + MANIFEST);
    }

    @Test
    void aMalformedLoginToken() throws Exception {
        mockMvc.perform(get(MANIFEST).header(HttpHeaders.AUTHORIZATION, "Bearer " + MALFORMED)).andExpect(status().isUnauthorized());

        assertOneWarning("ACCESS token rejected");
    }

    @Test
    void noCredentialsAtAll() throws Exception {
        mockMvc.perform(get(MANIFEST)).andExpect(status().isUnauthorized());

        assertOneWarning("Unauthorized GET " + MANIFEST);
    }

    static Stream<Arguments> graphQlRequests() {
        return Stream.of(
                Arguments.of("mutation { login(input: {username: \"sekret@example.com\", password: \"sekret\"}) { token } }", null, "s***@example.com"),
                Arguments.of("mutation { login(input: {username: \"nobody\", password: \"sekret\"}) { token } }", null, "nobody"),
                Arguments.of("mutation { refreshToken(refreshToken: \"" + MALFORMED + "\") { token } }", null, "REFRESH token rejected"),
                Arguments.of("mutation { resetPassword(token: \"" + MALFORMED + "\", newPassword: \"Passw0rds\") { token } }", null, "PASSWORD_RESET token rejected"),
                Arguments.of("{ me { username } }", MALFORMED, "ACCESS token rejected"),
                Arguments.of("{ me { username } }", null, "no valid authentication"));
    }

    @ParameterizedTest
    @MethodSource("graphQlRequests")
    void aRefusedGraphQlRequest(String document, String bearer, String logged) throws Exception {
        var request = post("/graphql").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .content(new Gson().toJson(Map.of("query", document)));
        if (bearer != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        mockMvc.perform(request).andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].extensions.errorCode").value("UNAUTHENTICATED"));

        assertOneWarning(logged);
    }

    static Stream<Arguments> mistakes() {
        return Stream.of(
                Arguments.of("GET", MANIFEST + "?from=2024-05-19", 400, "'to'"),
                Arguments.of("GET", MANIFEST + "?to=2024-05-19", 400, "'from'"),
                Arguments.of("GET", "/api/v1/promotion/nonsense", 404, "nonsense"),
                Arguments.of("PUT", MANIFEST, 405, "PUT"));
    }

    @ParameterizedTest
    @MethodSource("mistakes")
    void aMistakenRestRequestIsTheCallersError(String method, String url, int status, String named) throws Exception {
        var request = "PUT".equals(method) ? put(url) : get(url);
        mockMvc.perform(request.header(DevInstance.TOKEN_HEADER, PROMOTION_TOKEN))
                .andExpect(status().is(status))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains(named));

        assertOneWarning(method);
    }

    private void assertOneWarning(String logged) {
        List<ILoggingEvent> problems = List.copyOf(appender.list).stream().filter(event -> event.getLevel().isGreaterOrEqual(Level.WARN)).toList();
        assertThat(problems).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).contains(logged).doesNotContain("\n", "\r");
        });
        assertThat(List.copyOf(appender.list)).extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(message -> assertThat(message).doesNotContain("sekret", MALFORMED));
    }
}
