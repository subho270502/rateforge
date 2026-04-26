package com.gateway.ratelimit;

import com.gateway.model.RateLimitResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/**
 * Token Bucket Rate Limiter
 *
 * <p>Models a bucket that fills at a constant refill rate up to a maximum capacity.
 * Requests consume one token each; requests arriving to an empty bucket are rejected.
 * This allows short bursts up to the bucket capacity while enforcing an average rate.</p>
 *
 * <p>State per client-route pair stored as two Redis strings:</p>
 * <ul>
 *   <li>{@code ratelimit:tb:tokens:{clientId}:{route}} — current token count (float)</li>
 *   <li>{@code ratelimit:tb:ts:{clientId}:{route}}     — last-refill timestamp (epoch ms)</li>
 * </ul>
 *
 * <p>Refill formula: {@code new_tokens = min(capacity, current + elapsed_seconds * refill_rate)}</p>
 */
@Slf4j
@Component("token_bucket")
@RequiredArgsConstructor
public class TokenBucketRateLimiter implements RateLimitAlgorithm {

    private final ReactiveStringRedisTemplate redis;

    // Default values used when windowSeconds / limit are passed in.
    // capacity = limit, refillRate = limit / windowSeconds
    private static final long DEFAULT_TTL_SECONDS = 300;

    @Override
    public String name() {
        return "token_bucket";
    }

    @Override
    public Mono<RateLimitResult> isAllowed(
            String clientId, String route, long limit, long windowSeconds) {

        long capacity = limit;
        double refillRate = (double) limit / windowSeconds; // tokens per second

        String tokensKey = "ratelimit:tb:tokens:" + clientId + ":" + route;
        String tsKey     = "ratelimit:tb:ts:"     + clientId + ":" + route;
        long now = Instant.now().toEpochMilli();

        return Mono.zip(
            redis.opsForValue().get(tokensKey).defaultIfEmpty(String.valueOf(capacity)),
            redis.opsForValue().get(tsKey).defaultIfEmpty(String.valueOf(now))
        ).flatMap(tuple -> {
            double currentTokens = Double.parseDouble(tuple.getT1());
            long lastRefill = Long.parseLong(tuple.getT2());

            // Calculate tokens to add based on time elapsed since last refill
            double elapsedSeconds = (now - lastRefill) / 1000.0;
            double refilled = Math.min(capacity, currentTokens + elapsedSeconds * refillRate);

            if (refilled >= 1.0) {
                double newTokens = refilled - 1.0;
                return redis.opsForValue().set(tokensKey, String.format("%.4f", newTokens),
                        Duration.ofSeconds(DEFAULT_TTL_SECONDS))
                    .then(redis.opsForValue().set(tsKey, String.valueOf(now),
                        Duration.ofSeconds(DEFAULT_TTL_SECONDS)))
                    .thenReturn(RateLimitResult.builder()
                        .allowed(true)
                        .remainingTokens((long) newTokens)
                        .retryAfterMillis(0)
                        .algorithm(name())
                        .route(route)
                        .clientId(clientId)
                        .build());
            } else {
                // Time until next token becomes available
                double deficit = 1.0 - refilled;
                long retryAfterMs = (long) (deficit / refillRate * 1000);
                return Mono.just(RateLimitResult.builder()
                    .allowed(false)
                    .remainingTokens(0)
                    .retryAfterMillis(retryAfterMs)
                    .algorithm(name())
                    .route(route)
                    .clientId(clientId)
                    .build());
            }
        })
        .doOnError(e -> log.error(
            "[TokenBucket] Redis error for client={} route={}: {}", clientId, route, e.getMessage()))
        .onErrorReturn(RateLimitResult.builder()
            .allowed(true).remainingTokens(-1).retryAfterMillis(0)
            .algorithm(name()).route(route).clientId(clientId).build());
    }
}
