package com.gateway.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;

/**
 * Defines all upstream service routes with:
 * - Resilience4j circuit-breaker per route
 * - Automatic retry (2x) for transient failures
 * - Fallback URIs forwarded internally
 * - Response headers identifying the gateway route
 */
@Configuration
public class GatewayConfig {

    @Value("${gateway.services.users-url:http://localhost:8081}")
    private String usersUrl;

    @Value("${gateway.services.orders-url:http://localhost:8082}")
    private String ordersUrl;

    @Value("${gateway.services.products-url:http://localhost:8083}")
    private String productsUrl;

    @Bean
    public RouteLocator routes(RouteLocatorBuilder builder) {
        return builder.routes()

            // ── Users Service ──────────────────────────────────────────────
            .route("users-service", r -> r
                .path("/users/**")
                .filters(f -> f
                    .circuitBreaker(c -> c
                        .setName("users-cb")
                        .setFallbackUri("forward:/fallback/users"))
                    .retry(config -> config
                        .setRetries(2)
                        .setMethods(
                            org.springframework.http.HttpMethod.GET))
                    .addResponseHeader("X-Gateway-Route", "users-service")
                    .addResponseHeader("X-Gateway-Version", "1.0.0"))
                .uri(usersUrl))

            // ── Orders Service ─────────────────────────────────────────────
            .route("orders-service", r -> r
                .path("/orders/**")
                .filters(f -> f
                    .circuitBreaker(c -> c
                        .setName("orders-cb")
                        .setFallbackUri("forward:/fallback/orders"))
                    .retry(config -> config
                        .setRetries(2)
                        .setMethods(
                            org.springframework.http.HttpMethod.GET))
                    .addResponseHeader("X-Gateway-Route", "orders-service"))
                .uri(ordersUrl))

            // ── Products Service ───────────────────────────────────────────
            .route("products-service", r -> r
                .path("/products/**")
                .filters(f -> f
                    .circuitBreaker(c -> c
                        .setName("products-cb")
                        .setFallbackUri("forward:/fallback/products"))
                    .addResponseHeader("X-Gateway-Route", "products-service"))
                .uri(productsUrl))

            .build();
    }
}
