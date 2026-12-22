package org.stapledon;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

/**
 * Base class for GraphQL resolver tests over HTTP.
 */
@Slf4j
@Getter
public abstract class AbstractHttpGraphQlIntegrationTest extends AbstractSpringIntegrationTest {

    @Autowired
    protected HttpGraphQlTester graphQlTester;

    /**
     * Create a test user with the given username and attempt to authenticate
     * Handles errors gracefully.
     */
    protected String authenticateUser() {
        try {
            StapledonAccountGivens.GivenAccountContext context = givens.givenUser();
            String jwtToken = context.authenticate();
            log.info("Using test user: {}", context.getUsername());
            graphQlTester = getGraphQlTester()
                    .mutate()
                    .headers(h -> h.setBearerAuth(jwtToken))
                    .build();

            return jwtToken;
        } catch (Exception e) {
            log.error("Error authenticating user: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Authenticate as an operator user with OPERATOR role for operational queries.
     */
    protected String authenticateAsOperator() {
        try {
            StapledonAccountGivens.GivenAccountContext context = givens.givenUser();
            context.setRoles(java.util.List.of("USER", "OPERATOR"));
            String jwtToken = context.authenticate();
            log.info("Using operator user: {}", context.getUsername());
            graphQlTester = getGraphQlTester()
                    .mutate()
                    .headers(h -> h.setBearerAuth(jwtToken))
                    .build();

            return jwtToken;
        } catch (Exception e) {
            log.error("Error authenticating operator: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Authenticate as an admin user with ADMIN role for @hasRole-protected operations.
     */
    protected String authenticateAsAdmin() {
        try {
            StapledonAccountGivens.GivenAccountContext context = givens.givenAdministrator();
            context.setRoles(java.util.List.of("USER", "ADMIN"));
            String jwtToken = context.authenticate();
            log.info("Using admin user: {}", context.getUsername());
            graphQlTester = getGraphQlTester()
                    .mutate()
                    .headers(h -> h.setBearerAuth(jwtToken))
                    .build();

            return jwtToken;
        } catch (Exception e) {
            log.error("Error authenticating admin: {}", e.getMessage());
            return null;
        }
    }
}
