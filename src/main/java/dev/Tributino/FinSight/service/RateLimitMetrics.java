package dev.Tributino.FinSight.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class RateLimitMetrics {

    private final MeterRegistry registry;

    @Autowired
    public RateLimitMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this.registry = registryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public RateLimitMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void blocked(String limit) {
        registry.counter("finsight.ratelimit.blocked", "limit", limit).increment();
    }

    public void redisError(boolean failClosed) {
        registry.counter("finsight.ratelimit.redis.errors",
                "policy", failClosed ? "fail_closed" : "fail_open").increment();
    }
}
