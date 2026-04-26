package com.gateway.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Integration test that verifies the gateway starts correctly.
 * Redis and upstream services are not required for these smoke tests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@TestPropertySource(properties = {
    "spring.data.redis.host=localhost",
    "spring.data.redis.port=6379",
    "rate-limit.fail-open=true",
    "logging.level.com.gateway=WARN"
})
@DisplayName("Gateway integration smoke tests")
class GatewayIntegrationTest {

    @Autowired
    WebTestClient webTestClient;

    @Test
    @DisplayName("actuator health endpoint should return 200")
    void actuatorHealthReturns200() {
        webTestClient.get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isOk();
    }

    @Test
    @DisplayName("admin rate-limit config endpoint should return 200")
    void adminConfigEndpointReturns200() {
        webTestClient.get()
            .uri("/admin/rate-limit/config")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.defaultAlgorithm").isEqualTo("sliding_window");
    }

    @Test
    @DisplayName("prometheus metrics endpoint should return 200")
    void prometheusEndpointReturns200() {
        webTestClient.get()
            .uri("/actuator/prometheus")
            .exchange()
            .expectStatus().isOk();
    }
}
