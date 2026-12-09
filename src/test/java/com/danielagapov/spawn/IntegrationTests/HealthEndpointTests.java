package com.danielagapov.spawn.IntegrationTests;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Railway's deploy healthcheck calls GET /health with no credentials. It must answer 200 through
 * the full security filter chain, or every deploy would be marked failed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:healthtestdb-${random.uuid};MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.profiles.active=test"
})
class HealthEndpointTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unauthenticatedGetHealthReturns200() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void healthIsNotRateLimited() throws Exception {
        // The normal rate limit is 60 requests a minute per IP; a healthcheck must never trip anything like it.
        for (int i = 0; i < 100; i++) {
            mockMvc.perform(get("/health")).andExpect(status().isOk());
        }
    }

    @Test
    void healthIsGetOnly() throws Exception {
        // Only GET is permitted without auth; anything else on /health still needs credentials.
        mockMvc.perform(post("/health")).andExpect(status().isUnauthorized());
    }
}
