package com.gateway.filter;

import com.gateway.ratelimit.CustomRateLimiterRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * WebFilter that enforces per-client rate limiting at the gateway edge.
 *
 * <p>Execution order: runs before routing (Order = -100).</p>
 *
 * <p>Client resolution priority:</p>
 * <ol>
 *   <li>X-API-Key header</li>
 *   <li>Authorization: Bearer token (first 8 chars used as identifier)</li>
 *   <li>Originating IP address</li>
 * </ol>
 *
 * <p>On rejection, returns HTTP 429 with headers:</p>
 * <ul>
 *   <li>{@code X-RateLimit-Remaining} — remaining quota</li>
 *   <li>{@code X-RateLimit-Algorithm} — algorithm that decided</li>
 *   <li>{@code Retry-After}           — seconds to wait before retrying</li>
 * </ul>
 */
@Slf4j
@Order(-100)
@Component
@RequiredArgsConstructor
public class RateLimitFilter implements WebFilter {

    private final CustomRateLimiterRegistry registry;
    private final MeterRegistry meterRegistry;

    // Paths that skip rate limiting
    private static final java.util.Set<String> SKIP_PATHS = java.util.Set.of(
        "/actuator", "/actuator/health", "/actuator/prometheus",
        "/fallback", "/favicon.ico"
    );

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();

        // Skip actuator and fallback endpoints
        if (SKIP_PATHS.stream().anyMatch(path::startsWith)) {
            return chain.filter(exchange);
        }

        String clientId = resolveClientId(exchange);
        String route    = resolveRoute(exchange);

        long startNs = System.nanoTime();

        return registry.enforce(clientId, route)
            .flatMap(result -> {
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

                // Record overhead latency as Prometheus histogram
                Timer.builder("gateway.ratelimit.overhead.ms")
                    .tag("algorithm", result.getAlgorithm())
                    .tag("route", route)
                    .register(meterRegistry)
                    .record(elapsedMs, TimeUnit.MILLISECONDS);

                // Always set informational headers
                var headers = exchange.getResponse().getHeaders();
                headers.set("X-RateLimit-Remaining", String.valueOf(result.getRemainingTokens()));
                headers.set("X-RateLimit-Algorithm", result.getAlgorithm());
                headers.set("X-RateLimit-Client",    clientId);

                if (result.isAllowed()) {
                    meterRegistry.counter("gateway.ratelimit.allowed.total",
                        "route", route, "algorithm", result.getAlgorithm()).increment();
                    return chain.filter(exchange);

                } else {
                    meterRegistry.counter("gateway.ratelimit.rejected.total",
                        "route", route, "algorithm", result.getAlgorithm()).increment();

                    log.warn("[RateLimit] REJECTED client={} route={} algo={} retryAfterMs={}",
                        clientId, route, result.getAlgorithm(), result.getRetryAfterMillis());

                    var response = exchange.getResponse();
                    response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                    response.getHeaders().set("Retry-After",
                        String.valueOf(result.getRetryAfterMillis() / 1000));

                    String body = """
                        {
                          "status": 429,
                          "error": "Too Many Requests",
                          "message": "Rate limit exceeded. Retry after %d ms.",
                          "route": "%s",
                          "algorithm": "%s"
                        }
                        """.formatted(
                            result.getRetryAfterMillis(),
                            result.getRoute(),
                            result.getAlgorithm());

                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    var buffer = response.bufferFactory().wrap(bytes);
                    return response.writeWith(Mono.just(buffer));
                }
            });
    }

    /**
     * Resolves a stable client identifier from the request.
     * X-API-Key > Bearer token prefix > remote IP.
     */
    private String resolveClientId(ServerWebExchange exchange) {
        var headers = exchange.getRequest().getHeaders();

        String apiKey = headers.getFirst("X-API-Key");
        if (apiKey != null && !apiKey.isBlank()) {
            return "key:" + apiKey.trim();
        }

        String auth = headers.getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ") && auth.length() > 15) {
            return "bearer:" + auth.substring(7, 15);
        }

        // X-Forwarded-For handles reverse-proxy / load-balancer scenarios
        String forwarded = headers.getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }

        var remote = exchange.getRequest().getRemoteAddress();
        return remote != null
            ? "ip:" + remote.getAddress().getHostAddress()
            : "ip:unknown";
    }

    /**
     * Extracts the first path segment as the route identifier.
     * "/users/123/profile" → "users"
     */
    private String resolveRoute(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        String[] segments = path.split("/");
        return segments.length > 1 && !segments[1].isBlank() ? segments[1] : "default";
    }
}
