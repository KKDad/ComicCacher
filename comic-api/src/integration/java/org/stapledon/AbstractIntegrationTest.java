package org.stapledon;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import lombok.Getter;

/**
 * Base class for tests that call the REST API through MockMvc.
 */
@Getter
public abstract class AbstractIntegrationTest extends AbstractSpringIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;
}
