package com.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Binds rate-limit settings from application.yml under the 'rate-limit' prefix.
 * Supports global defaults and per-route overrides.
 */
@Data
@ConfigurationProperties(prefix = "rate-limit")
public class RateLimitProperties {

    /** Algorithm to use globally: sliding_window | token_bucket | leaky_bucket */
    private String defaultAlgorithm = "sliding_window";

    /** Global default: max requests per window */
    private long defaultLimit = 100;

    /** Global default: window size in seconds */
    private long defaultWindowSeconds = 60;

    /** Fail-open: if Redis is unreachable, allow requests through */
    private boolean failOpen = true;

    /** Per-route overrides: key = route name, value = RouteConfig */
    private Map<String, RouteConfig> routes = new HashMap<>();

    @Data
    public static class RouteConfig {
        private String algorithm;
        private Long limit;
        private Long windowSeconds;
        private Long capacity;      // for token bucket / leaky bucket
        private Double refillRate;  // tokens per second
    }
}
