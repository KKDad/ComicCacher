package org.stapledon;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.stapledon.api.dto.auth.AuthRequest;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

/**
 * Base class for tests that call the REST API through MockMvc.
 */
@Slf4j
@Getter
public abstract class AbstractIntegrationTest extends AbstractSpringIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    /**
     * Create a test user with the given username and attempt to authenticate
     * Handles errors gracefully.
     */
    protected String authenticateUser() {
        try {
            StapledonAccountGivens.GivenAccountContext context = givens.givenUser();
            log.info("Using test user: {}", context.getUsername());

            return authenticateAndGetToken(context.getUsername(), context.getPassword());
        } catch (Exception e) {
            log.error("Error authenticating user: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Authenticate with the given credentials and extract JWT token from response.
     */
    protected String authenticateAndGetToken(String username, String password) throws Exception {
        try {
            AuthRequest authRequest = new AuthRequest(username, password);

            log.debug("Authenticating with: {} / {}", username, password);

            MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(authRequest)))
                    .andDo(print())
                    .andReturn();

            // If authentication failed, return null
            if (result.getResponse().getStatus() != 200) {
                log.warn("Authentication failed with status: {}", result.getResponse().getStatus());
                return null;
            }

            String responseContent = result.getResponse().getContentAsString();

            return extractFromResponse(responseContent, "data.token", String.class);
        } catch (Exception e) {
            log.error("Error during authentication: {}", e.getMessage());
            throw e;
        }
    }

    /**
     * Extract a value from a JSON response by path.
     */
    @SuppressWarnings("unchecked")
    protected <T> T extractFromResponse(String responseContent, String path, Class<T> clazz) {
        try {
            JsonNode root = objectMapper.readTree(responseContent);
            String[] pathParts = path.split("\\.");

            JsonNode current = root;
            for (String part : pathParts) {
                current = current.path(part);
            }

            if (current.isNull() || current.isMissingNode()) {
                return null;
            }

            if (clazz == String.class) {
                return (T) current.asText();
            } else if (clazz == Integer.class) {
                return (T) Integer.valueOf(current.asInt());
            } else if (clazz == Boolean.class) {
                return (T) Boolean.valueOf(current.asBoolean());
            } else {
                return objectMapper.treeToValue(current, clazz);
            }
        } catch (Exception e) {
            log.error("Error extracting from response: {} - {}", path, e.getMessage());
            return null;
        }
    }
}
