package com.gateway.controller;

import com.gateway.config.RateLimitProperties;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Admin endpoints for observing and managing rate limit state.
 *
 * <p>Endpoints:</p>
 * <ul>
 *   <li>GET  /admin/rate-limit/config         — current configuration</li>
 *   <li>GET  /admin/rate-limit/status/{client} — Redis counters for a client</li>
 *   <li>DELETE /admin/rate-limit/reset/{client} — clear all Redis keys for a client</li>
 * </ul>
 */
@RestController
@RequestMapping("/admin/rate-limit")
@RequiredArgsConstructor
public class RateLimitAdminController {

    private final RateLimitProperties properties;
    private final ReactiveStringRedisTemplate redis;
    private final MeterRegistry meterRegistry;

    /** Return the current rate-limit configuration */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("defaultAlgorithm",   properties.getDefaultAlgorithm());
        config.put("defaultLimit",        properties.getDefaultLimit());
        config.put("defaultWindowSeconds",properties.getDefaultWindowSeconds());
        config.put("failOpen",            properties.isFailOpen());
        config.put("routeOverrides",      properties.getRoutes());
        return ResponseEntity.ok(config);
    }

    /** Check how many requests a client has made in the current window */
    @GetMapping("/status/{clientId}")
    public Mono<ResponseEntity<Map<String, Object>>> getClientStatus(@PathVariable String clientId) {
        String pattern = "ratelimit:*:" + clientId + ":*";
        return redis.keys(pattern)
            .collectList()
            .map(keys -> {
                Map<String, Object> status = new HashMap<>();
                status.put("clientId", clientId);
                status.put("activeKeys", keys);
                status.put("keyCount", keys.size());
                return ResponseEntity.ok(status);
            });
    }

    /** Reset (clear) all rate-limit state for a specific client */
    @DeleteMapping("/reset/{clientId}")
    public Mono<ResponseEntity<Map<String, Object>>> resetClient(@PathVariable String clientId) {
        String pattern = "ratelimit:*:" + clientId + ":*";
        return redis.keys(pattern)
            .flatMap(redis::delete)
            .count()
            .map(deleted -> {
                Map<String, Object> result = new HashMap<>();
                result.put("clientId", clientId);
                result.put("deletedKeys", deleted);
                result.put("message", "Rate limit state cleared for client: " + clientId);
                return ResponseEntity.ok(result);
            });
    }

    /** Health check with metric summary */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> health = new HashMap<>();
        health.put("status", "UP");
        health.put("metricsCount", meterRegistry.getMeters().size());
        return ResponseEntity.ok(health);
    }
}
