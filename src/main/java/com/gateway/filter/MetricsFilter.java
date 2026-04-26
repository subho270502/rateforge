package com.gateway.filter;

import io.micrometer.core.instrument.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * WebFilter that records per-route latency histograms and request counters,
 * all exported via Micrometer to the Prometheus endpoint.
 *
 * Metrics:
 * - gateway.request.duration → latency histogram
 * - gateway.requests.total  → request counter
 * - gateway.active.requests → active requests gauge
 */
@Slf4j
@Order(-90)
@Component
@RequiredArgsConstructor
public class MetricsFilter implements WebFilter {

    private final MeterRegistry meterRegistry;

    // ✅ Store active requests per route
    private final ConcurrentHashMap<String, AtomicInteger> activeRequests = new ConcurrentHashMap<>();

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {

        String path   = exchange.getRequest().getPath().pathWithinApplication().value();
        String route  = extractRoute(path);
        String method = exchange.getRequest().getMethod().name();

        // ✅ Get or create active counter per route
        AtomicInteger active = activeRequests.computeIfAbsent(route, r -> {
            AtomicInteger value = new AtomicInteger(0);

            meterRegistry.gauge("gateway.active.requests",
                    List.of(Tag.of("route", r)),
                    value);

            return value;
        });

        // ✅ Increment active requests
        active.incrementAndGet();

        // ✅ Start timer
        Timer.Sample sample = Timer.start(meterRegistry);

        return chain.filter(exchange)
                .doFinally(signalType -> {

                    // ✅ Decrement active requests
                    active.decrementAndGet();

                    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());

                    int statusCode = 0;
                    if (exchange.getResponse().getStatusCode() != null) {
                        statusCode = exchange.getResponse().getStatusCode().value();
                    }

                    String status = String.valueOf(statusCode);

                    // ✅ Stop timer properly
                    sample.stop(
                            Timer.builder("gateway.request.duration")
                                    .tags("route", route,
                                            "status", status,
                                            "method", method)
                                    .publishPercentileHistogram()
                                    .register(meterRegistry)
                    );

                    // ✅ Request counter
                    meterRegistry.counter("gateway.requests.total",
                                    "route", route,
                                    "status", status,
                                    "method", method)
                            .increment();

                    log.debug("[Metrics] route={} method={} status={}",
                            route, method, status);
                });
    }

    private String extractRoute(String path) {
        String[] segments = path.split("/");
        return segments.length > 1 && !segments[1].isBlank()
                ? segments[1]
                : "root";
    }
}