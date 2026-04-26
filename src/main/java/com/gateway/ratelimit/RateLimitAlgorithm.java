package com.gateway.ratelimit;

import com.gateway.model.RateLimitResult;
import reactor.core.publisher.Mono;

/**
 * Strategy interface for pluggable rate-limiting algorithms.
 *
 * <p>Each implementation is a Spring bean with a qualifier matching
 * the algorithm name (sliding_window, token_bucket, leaky_bucket).
 * The filter chain selects an implementation at runtime based on
 * per-route configuration.</p>
 */
public interface RateLimitAlgorithm {

    /**
     * Decides whether the given client is allowed to proceed on the given route.
     *
     * @param clientId resolved client identifier (api-key, bearer prefix, or IP)
     * @param route    route/service name derived from the request path
     * @param limit    maximum requests allowed in the configured window
     * @param windowSeconds duration of the sliding window in seconds
     * @return a Mono emitting a {@link RateLimitResult}; never empty, never error (fail-open)
     */
    Mono<RateLimitResult> isAllowed(String clientId, String route, long limit, long windowSeconds);

    /** Human-readable algorithm name, used as a metric tag. */
    String name();
}
