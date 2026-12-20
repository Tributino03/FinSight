package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Bucket;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Rule;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static dev.Tributino.FinSight.config.ConcurrencySupport.eventually;
import static dev.Tributino.FinSight.config.ConcurrencySupport.runConcurrently;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimiterServiceIT extends AbstractRateLimitIT {

    @Autowired
    private RateLimiterService limiter;

    @Nested
    @DisplayName("fixed window")
    class FixedWindow {

        @Test
        @DisplayName("Should block after the limit and report a Retry-After within the window")
        void blocksAfterLimitAndReportsRetryAfter() {
            Rule rule = new Rule(3, Duration.ofMinutes(1), true);

            for (int i = 0; i < 3; i++) {
                assertThat(limiter.consume("k", rule).allowed()).isTrue();
            }
            Decision blocked = limiter.consume("k", rule);

            assertThat(blocked.allowed()).isFalse();
            assertThat(blocked.retryAfterSeconds()).isBetween(1L, 60L);
        }

        @Test
        @DisplayName("Should allow again after the window expires")
        void counterExpiresAfterWindow() throws Exception {
            Rule rule = new Rule(1, Duration.ofSeconds(1), true);

            assertThat(limiter.consume("k", rule).allowed()).isTrue();
            assertThat(limiter.consume("k", rule).allowed()).isFalse();

            assertThat(eventually(Duration.ofSeconds(5), () -> limiter.consume("k", rule).allowed()))
                    .as("the counter must expire and allow a new attempt")
                    .isTrue();
        }

        @Test
        @DisplayName("Should let exactly 10 of 100 simultaneous attempts pass (Lua atomicity)")
        void isAtomicUnderConcurrency() throws Exception {
            Rule rule = new Rule(10, Duration.ofMinutes(1), true);

            long allowed = runConcurrently(100, () -> limiter.consume("k", rule).allowed())
                    .stream()
                    .filter(outcome -> Boolean.TRUE.equals(outcome.value()))
                    .count();

            assertThat(allowed).isEqualTo(10);
        }

        @Test
        @DisplayName("peek must not consume and reset must clear the counter")
        void peekDoesNotConsumeAndResetClears() {
            Rule rule = new Rule(2, Duration.ofMinutes(1), true);

            limiter.recordAttempt("k", rule);
            limiter.recordAttempt("k", rule);
            assertThat(limiter.peek("k", rule).allowed()).isFalse();
            assertThat(limiter.peek("k", rule).allowed()).isFalse();

            limiter.reset("k");
            assertThat(limiter.peek("k", rule).allowed()).isTrue();
        }
    }

    @Nested
    @DisplayName("token bucket")
    class TokenBucket {

        @Test
        @DisplayName("Should allow a burst up to the capacity and then block")
        void allowsBurstThenBlocks() {
            Bucket bucket = new Bucket(5, 60, Duration.ofMinutes(1), true); // burst 5, 1 token/s

            for (int i = 0; i < 5; i++) {
                assertThat(limiter.consumeToken("b", bucket, 1).allowed()).isTrue();
            }
            Decision blocked = limiter.consumeToken("b", bucket, 1);

            assertThat(blocked.allowed()).isFalse();
            assertThat(blocked.retryAfterSeconds()).isBetween(1L, 2L);
        }

        @Test
        @DisplayName("Should refill tokens over time")
        void refillsOverTime() throws Exception {
            Bucket bucket = new Bucket(2, 10, Duration.ofSeconds(1), true); // 10 tokens/s

            limiter.consumeToken("b", bucket, 1);
            limiter.consumeToken("b", bucket, 1);
            assertThat(limiter.consumeToken("b", bucket, 1).allowed()).isFalse();

            assertThat(eventually(Duration.ofSeconds(5), () -> limiter.consumeToken("b", bucket, 1).allowed()))
                    .as("the bucket must refill")
                    .isTrue();
        }

        @Test
        @DisplayName("Should let exactly 10 of 100 simultaneous requests pass (Lua atomicity)")
        void isAtomicUnderConcurrency() throws Exception {
            Bucket bucket = new Bucket(10, 1, Duration.ofHours(1), true); // refill desprezível no teste

            long allowed = runConcurrently(100, () -> limiter.consumeToken("b", bucket, 1).allowed())
                    .stream()
                    .filter(outcome -> Boolean.TRUE.equals(outcome.value()))
                    .count();

            assertThat(allowed).isEqualTo(10);
        }

        @Test
        @DisplayName("Should charge more tokens for a more expensive operation")
        void costConsumesMoreTokens() {
            Bucket bucket = new Bucket(10, 1, Duration.ofHours(1), true);

            assertThat(limiter.consumeToken("b", bucket, 8).allowed()).isTrue();
            assertThat(limiter.consumeToken("b", bucket, 5).allowed()).isFalse(); // restam ~2
            assertThat(limiter.consumeToken("b", bucket, 2).allowed()).isTrue();
        }
    }

    @Nested
    @DisplayName("failure policy when Redis is unavailable")
    class FailurePolicy {

        @Test
        @DisplayName("Fail-closed: should throw RateLimiterUnavailableException")
        void failClosedThrows() {
            RateLimiterService deadRedis = limiterWithDeadRedis();
            Rule rule = new Rule(1, Duration.ofMinutes(1), true);

            assertThatThrownBy(() -> deadRedis.consume("k", rule))
                    .isInstanceOf(RateLimiterUnavailableException.class);
            assertThatThrownBy(() -> deadRedis.peek("k", rule))
                    .isInstanceOf(RateLimiterUnavailableException.class);
            assertThatThrownBy(() -> deadRedis.consumeToken("b", new Bucket(1, 1, Duration.ofMinutes(1), true), 1))
                    .isInstanceOf(RateLimiterUnavailableException.class);
        }

        @Test
        @DisplayName("Fail-open: should allow the request")
        void failOpenAllows() {
            RateLimiterService deadRedis = limiterWithDeadRedis();

            assertThat(deadRedis.consume("k", new Rule(1, Duration.ofMinutes(1), false)).allowed()).isTrue();
            assertThat(deadRedis.consumeToken("b", new Bucket(1, 1, Duration.ofMinutes(1), false), 1).allowed())
                    .isTrue();
        }

        @Test
        @DisplayName("recordAttempt and reset must never throw (a 401 must not become a 503)")
        void bestEffortOperationsNeverThrow() {
            RateLimiterService deadRedis = limiterWithDeadRedis();

            deadRedis.recordAttempt("k", new Rule(1, Duration.ofMinutes(1), true));
            deadRedis.reset("k");
        }

        private RateLimiterService limiterWithDeadRedis() {
            LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                    .commandTimeout(Duration.ofSeconds(1))
                    .build();

            LettuceConnectionFactory factory = new LettuceConnectionFactory(
                    new RedisStandaloneConfiguration("localhost", 1), client);
            factory.afterPropertiesSet();

            StringRedisTemplate template = new StringRedisTemplate(factory);
            template.afterPropertiesSet();

            return new RateLimiterService(template, new RateLimitMetrics(new SimpleMeterRegistry()));
        }

        @Test
        @DisplayName("tryMarkOnce never throws and returns false when Redis is down")
        void markerFailsQuietly() {
            assertThat(limiterWithDeadRedis().tryMarkOnce("k", Duration.ofMinutes(1))).isFalse();
        }
    }

    @Nested
    @DisplayName("one-shot marker")
    class OneShotMarker {

        @Test
        @DisplayName("Only the first caller wins within the TTL, and the marker expires")
        void firstWinsThenExpires() throws Exception {
            assertThat(limiter.tryMarkOnce("m", Duration.ofSeconds(1))).isTrue();
            assertThat(limiter.tryMarkOnce("m", Duration.ofSeconds(1))).isFalse();

            assertThat(eventually(Duration.ofSeconds(5), () -> limiter.tryMarkOnce("m", Duration.ofSeconds(1))))
                    .as("the marker must expire").isTrue();
        }

        @Test
        @DisplayName("Exactly one of 50 simultaneous callers wins")
        void atomicUnderConcurrency() throws Exception {
            long winners = runConcurrently(50, () -> limiter.tryMarkOnce("m", Duration.ofMinutes(1)))
                    .stream().filter(o -> Boolean.TRUE.equals(o.value())).count();

            assertThat(winners).isEqualTo(1);
        }
    }
}
