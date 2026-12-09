package com.danielagapov.spawn.shared.config;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Liveness/readiness probe for the platform (Railway's deploy healthcheck hits this).
 * <p>
 * Deliberately outside /api/v1, unauthenticated and not rate limited, and it touches no
 * database, Redis or other dependency: it answers 200 once the application context has
 * started and the web server is accepting requests, which is exactly the point at which
 * a new deploy may take over traffic from the old one.
 */
@RestController
public class HealthController {

    @GetMapping(value = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
