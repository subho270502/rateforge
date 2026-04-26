package com.gateway.ratelimit;

import com.gateway.model.RateLimitResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component("sliding_window")
@RequiredArgsConstructor
public class SlidingWindowRateLimiter implements RateLimitAlgorithm {

    private static final long TTL_BUFFER_SECONDS = 5;
    private static final RedisScript<List> SLIDING_WINDOW_SCRIPT = RedisScript.of(
            """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local windowMillis = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local ttlSeconds = tonumber(ARGV[4])
            local member = ARGV[5]
            local windowStart = now - windowMillis

            redis.call('ZREMRANGEBYSCORE', key, '-inf', '(' .. windowStart)
            local count = redis.call('ZCOUNT', key, windowStart, now)

            if count < limit then
                redis.call('ZADD', key, now, member)
                redis.call('EXPIRE', key, ttlSeconds)
                return {1, limit - count - 1, 0}
            end

            local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
            local retryAfter = windowMillis

            if oldest[2] ~= nil then
                retryAfter = math.max(0, tonumber(oldest[2]) + windowMillis - now)
            end

            return {0, 0, retryAfter}
            """,
            List.class
    );

    private final ReactiveStringRedisTemplate redis;

    @Override
    public String name() {
        return "sliding_window";
    }

    @Override
    public Mono<RateLimitResult> isAllowed(
            String clientId, String route, long limit, long windowSeconds) {

        String key = "ratelimit:sw:" + clientId + ":" + route;
        long now = Instant.now().toEpochMilli();
        long windowMillis = Duration.ofSeconds(windowSeconds).toMillis();
        String member = now + "-" + UUID.randomUUID();

        return redis.execute(
                        SLIDING_WINDOW_SCRIPT,
                        List.of(key),
                        List.of(
                                String.valueOf(now),
                                String.valueOf(windowMillis),
                                String.valueOf(limit),
                                String.valueOf(windowSeconds + TTL_BUFFER_SECONDS),
                                member
                        )
                )
                .single()
                .map(result -> buildResult(result, clientId, route))
                .doOnError(e -> log.error(
                        "[SlidingWindow] Redis error client={} route={} error={}",
                        clientId, route, e.getMessage()
                ))
                .onErrorReturn(buildFailOpen(clientId, route));
    }

    private RateLimitResult buildResult(List<?> scriptResult, String clientId, String route) {
        if (scriptResult == null || scriptResult.size() < 3) {
            throw new IllegalStateException("Unexpected sliding window script response: " + scriptResult);
        }

        return RateLimitResult.builder()
                .allowed(toLong(scriptResult.get(0)) == 1)
                .remainingTokens(toLong(scriptResult.get(1)))
                .retryAfterMillis(toLong(scriptResult.get(2)))
                .algorithm(name())
                .route(route)
                .clientId(clientId)
                .build();
    }

    private long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private RateLimitResult buildFailOpen(String clientId, String route) {
        return RateLimitResult.builder()
                .allowed(true)
                .remainingTokens(-1)
                .retryAfterMillis(0)
                .algorithm(name())
                .route(route)
                .clientId(clientId)
                .build();
    }
}
