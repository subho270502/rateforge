package com.gateway.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("SlidingWindowRateLimiter unit tests")
class SlidingWindowRateLimiterTest {

    @Mock
    ReactiveStringRedisTemplate redis;

    SlidingWindowRateLimiter limiter;

    @BeforeEach
    void setUp() {
        limiter = new SlidingWindowRateLimiter(redis);
    }

    @Test
    @DisplayName("should allow request when script reports remaining quota")
    void allowsRequestBelowLimit() {
        when(redis.execute(any(), anyList(), anyList()))
                .thenReturn(Flux.just(List.of(1L, 49L, 0L)));

        StepVerifier.create(limiter.isAllowed("client1", "users", 100, 60))
                .assertNext(result -> {
                    assertThat(result.isAllowed()).isTrue();
                    assertThat(result.getRemainingTokens()).isEqualTo(49);
                    assertThat(result.getRetryAfterMillis()).isZero();
                    assertThat(result.getAlgorithm()).isEqualTo("sliding_window");
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("should reject request when script reports limit exhausted")
    void rejectsRequestAtLimit() {
        when(redis.execute(any(), anyList(), anyList()))
                .thenReturn(Flux.just(List.of(0L, 0L, 30_000L)));

        StepVerifier.create(limiter.isAllowed("client1", "users", 100, 60))
                .assertNext(result -> {
                    assertThat(result.isAllowed()).isFalse();
                    assertThat(result.getRemainingTokens()).isZero();
                    assertThat(result.getRetryAfterMillis()).isEqualTo(30_000L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("should fail open when Redis is unavailable")
    void failsOpenOnRedisError() {
        when(redis.execute(any(), anyList(), anyList()))
                .thenReturn(Flux.error(new RuntimeException("Redis connection refused")));

        StepVerifier.create(limiter.isAllowed("client1", "users", 100, 60))
                .assertNext(result -> {
                    assertThat(result.isAllowed()).isTrue();
                    assertThat(result.getRemainingTokens()).isEqualTo(-1);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("algorithm name should be sliding_window")
    void algorithmName() {
        assertThat(limiter.name()).isEqualTo("sliding_window");
    }
}
