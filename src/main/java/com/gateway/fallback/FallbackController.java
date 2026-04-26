package com.gateway.fallback;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;

/**
 * Fallback handler invoked when a Resilience4j circuit breaker is OPEN.
 *
 * <p>Returns a structured JSON response with a 503 Service Unavailable,
 * preventing cascade failures from propagating to clients.</p>
 */
@Slf4j
@RestController
public class FallbackController {

    @RequestMapping("/fallback/users")
    public Mono<ResponseEntity<Map<String, Object>>> usersFallback(ServerWebExchange exchange) {
        return buildFallbackResponse("users-service", exchange);
    }

    @RequestMapping("/fallback/orders")
    public Mono<ResponseEntity<Map<String, Object>>> ordersFallback(ServerWebExchange exchange) {
        return buildFallbackResponse("orders-service", exchange);
    }

    @RequestMapping("/fallback/products")
    public Mono<ResponseEntity<Map<String, Object>>> productsFallback(ServerWebExchange exchange) {
        return buildFallbackResponse("products-service", exchange);
    }

    private Mono<ResponseEntity<Map<String, Object>>> buildFallbackResponse(
            String service, ServerWebExchange exchange) {

        String reason = exchange.getRequest().getHeaders()
            .getFirst("X-Gateway-Circuit-Breaker-Reason");

        log.warn("[CircuitBreaker] Fallback triggered for service={} reason={}",
            service, reason);

        Map<String, Object> body = Map.of(
            "status",    503,
            "error",     "Service Unavailable",
            "service",   service,
            "message",   "The upstream service is temporarily unavailable. " +
                         "Circuit breaker is OPEN. Please retry later.",
            "timestamp", Instant.now().toString()
        );

        return Mono.just(ResponseEntity
            .status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(body));
    }
}
