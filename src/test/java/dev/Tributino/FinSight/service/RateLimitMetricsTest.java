package dev.Tributino.FinSight.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RateLimitMetrics Tests")
class RateLimitMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final RateLimitMetrics metrics = new RateLimitMetrics(registry);

    @Test
    @DisplayName("should count blocked requests separately per rule")
    void shouldCountBlockedRequestsPerRule() {
        metrics.blocked("login_ip");
        metrics.blocked("login_ip");
        metrics.blocked("general");

        assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "login_ip").counter().count())
                .isEqualTo(2.0);
        assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "general").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("should tag Redis errors with the failure policy")
    void shouldTagRedisErrorsWithPolicy() {
        metrics.redisError(true);
        metrics.redisError(false);
        metrics.redisError(false);

        assertThat(registry.get("finsight.ratelimit.redis.errors").tag("policy", "fail_closed").counter().count())
                .isEqualTo(1.0);
        assertThat(registry.get("finsight.ratelimit.redis.errors").tag("policy", "fail_open").counter().count())
                .isEqualTo(2.0);
    }
}
