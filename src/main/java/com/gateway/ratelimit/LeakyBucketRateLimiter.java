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
 * Leaky Bucket Rate Limiter
 *
 * <p>Models a bucket with a hole: requests drip out at a constant rate regardless
 * of how quickly they arrive. Unlike the token bucket, no bursting is allowed —
 * the output rate is strictly uniform. Requests that arrive when the bucket is
 * full are immediately rejected.</p>
 *
 * <p>State per client-route pair:</p>
 * <ul>
 *   <li>{@code ratelimit:lb:queue:{clientId}:{route}} — current queue depth</li>
 *   <li>{@code ratelimit:lb:ts:{clientId}:{route}}    — last-processed timestamp</li>
 * </ul>
 *
 * <p>Drain formula: {@code drained = floor(elapsed_seconds * leak_rate)}</p>
 */
@Slf4j
@Component("leaky_bucket")
@RequiredArgsConstructor
public class LeakyBucketRateLimiter implements RateLimitAlgorithm {

    private final ReactiveStringRedisTemplate redis;

    private static final long DEFAULT_TTL_SECONDS = 300;

    @Override
    public String name() {
        return "leaky_bucket";
    }

    @Override
    public Mono<RateLimitResult> isAllowed(
            String clientId, String route, long limit, long windowSeconds) {

        long capacity = limit;
        double leakRate = (double) limit / windowSeconds; // requests drained per second

        String queueKey = "ratelimit:lb:queue:" + clientId + ":" + route;
        String tsKey    = "ratelimit:lb:ts:"    + clientId + ":" + route;
        long now = Instant.now().toEpochMilli();

        return Mono.zip(
            redis.opsForValue().get(queueKey).defaultIfEmpty("0"),
            redis.opsForValue().get(tsKey).defaultIfEmpty(String.valueOf(now))
        ).flatMap(tuple -> {
            long queueDepth = Long.parseLong(tuple.getT1());
            long lastLeak   = Long.parseLong(tuple.getT2());

            // Drain bucket based on elapsed time
            double elapsedSeconds = (now - lastLeak) / 1000.0;
            long drained = (long) (elapsedSeconds * leakRate);
            long currentQueue = Math.max(0, queueDepth - drained);

            if (currentQueue < capacity) {
                long newQueue = currentQueue + 1;
                return redis.opsForValue()
                    .set(queueKey, String.valueOf(newQueue), Duration.ofSeconds(DEFAULT_TTL_SECONDS))
                    .then(redis.opsForValue()
                        .set(tsKey, String.valueOf(now), Duration.ofSeconds(DEFAULT_TTL_SECONDS)))
                    .thenReturn(RateLimitResult.builder()
                        .allowed(true)
                        .remainingTokens(capacity - newQueue)
                        .retryAfterMillis(0)
                        .algorithm(name())
                        .route(route)
                        .clientId(clientId)
                        .build());
            } else {
                // Strict: no burst allowed — reject immediately
                long retryAfterMs = (long) (1.0 / leakRate * 1000);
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
            "[LeakyBucket] Redis error for client={} route={}: {}", clientId, route, e.getMessage()))
        .onErrorReturn(RateLimitResult.builder()
            .allowed(true).remainingTokens(-1).retryAfterMillis(0)
            .algorithm(name()).route(route).clientId(clientId).build());
    }
}
