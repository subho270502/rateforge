package com.gateway.model;

import lombok.Builder;
import lombok.Value;

/**
 * Immutable result returned by any rate-limiting algorithm.
 */
@Value
@Builder
public class RateLimitResult {

    /** Whether the request is permitted to proceed. */
    boolean allowed;

    /** Remaining quota in the current window / bucket. -1 means unknown (Redis error fallback). */
    long remainingTokens;

    /**
     * Milliseconds the client should wait before retrying.
     * Zero when the request is allowed.
     */
    long retryAfterMillis;

    /** Which algorithm produced this result: sliding_window | token_bucket | leaky_bucket */
    String algorithm;

    /** The route / service identifier this result applies to. */
    String route;

    /** The resolved client identifier (api-key, bearer prefix, or IP). */
    String clientId;
}
