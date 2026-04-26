package com.gateway.ratelimit;

import com.gateway.config.RateLimitProperties;
import com.gateway.model.RateLimitResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Registry that selects the correct {@link RateLimitAlgorithm} implementation
 * for a given route based on {@link RateLimitProperties} configuration.
 *
 * <p>All algorithm beans are injected as a list and indexed by their {@link RateLimitAlgorithm#name()}.
 * At runtime, {@link #enforce(String, String)} resolves the algorithm, limit, and window
 * for the route and delegates to the algorithm.</p>
 */
@Slf4j
@Service
public class CustomRateLimiterRegistry {

    private final Map<String, RateLimitAlgorithm> algorithms;
    private final RateLimitProperties properties;

    public CustomRateLimiterRegistry(List<RateLimitAlgorithm> algorithmList,
                                     RateLimitProperties properties) {
        this.algorithms = algorithmList.stream()
            .collect(Collectors.toMap(RateLimitAlgorithm::name, Function.identity()));
        this.properties = properties;
        log.info("Registered rate-limit algorithms: {}", this.algorithms.keySet());
    }

    /**
     * Enforce rate limiting for the given client on the given route.
     * Resolves per-route overrides; falls back to global defaults.
     */
    public Mono<RateLimitResult> enforce(String clientId, String route) {
        var routeConfig = properties.getRoutes().get(route);

        String algorithmName = routeConfig != null && routeConfig.getAlgorithm() != null
            ? routeConfig.getAlgorithm()
            : properties.getDefaultAlgorithm();

        long limit = routeConfig != null && routeConfig.getLimit() != null
            ? routeConfig.getLimit()
            : properties.getDefaultLimit();

        long windowSeconds = routeConfig != null && routeConfig.getWindowSeconds() != null
            ? routeConfig.getWindowSeconds()
            : properties.getDefaultWindowSeconds();

        RateLimitAlgorithm algorithm = algorithms.getOrDefault(algorithmName,
            algorithms.get(properties.getDefaultAlgorithm()));

        if (algorithm == null) {
            log.error("No algorithm found for name={}; allowing request", algorithmName);
            return Mono.just(RateLimitResult.builder()
                .allowed(true).remainingTokens(-1).retryAfterMillis(0)
                .algorithm("none").route(route).clientId(clientId).build());
        }

        log.debug("Rate-limit check: client={} route={} algorithm={} limit={} window={}s",
            clientId, route, algorithmName, limit, windowSeconds);

        return algorithm.isAllowed(clientId, route, limit, windowSeconds);
    }
}
