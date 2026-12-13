package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Bucket;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Rule;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    private static final String FIXED_WINDOW_LUA = """
            local count = redis.call('INCR', KEYS[1])
            local ttl = redis.call('TTL', KEYS[1])
            if count == 1 or ttl < 0 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
                ttl = tonumber(ARGV[1])
            end
            return {count, ttl}
            """;

    private static final String TOKEN_BUCKET_LUA = """
            local capacity = tonumber(ARGV[1])
            local refill_tokens = tonumber(ARGV[2])
            local refill_period_ms = tonumber(ARGV[3])
            local cost = tonumber(ARGV[4])

            local t = redis.call('TIME')
            local now_ms = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil or ts == nil then
                tokens = capacity
                ts = now_ms
            end

            local elapsed = math.max(0, now_ms - ts)
            tokens = math.min(capacity, tokens + elapsed * refill_tokens / refill_period_ms)

            local allowed = 0
            local retry_ms = 0
            if tokens >= cost then
                tokens = tokens - cost
                allowed = 1
            else
                retry_ms = math.ceil((cost - tokens) * refill_period_ms / refill_tokens)
            end

            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now_ms))
            redis.call('PEXPIRE', KEYS[1], math.ceil(capacity * refill_period_ms / refill_tokens) + 1000)
            return {allowed, retry_ms}
            """;

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final DefaultRedisScript<List> FIXED_WINDOW_SCRIPT =
            new DefaultRedisScript<>(FIXED_WINDOW_LUA, List.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final DefaultRedisScript<List> TOKEN_BUCKET_SCRIPT =
            new DefaultRedisScript<>(TOKEN_BUCKET_LUA, List.class);

    public record Decision(boolean allowed, long retryAfterSeconds) {

        public static Decision allow() {
            return new Decision(true, 0);
        }

        public static Decision deny(long retryAfterSeconds) {
            return new Decision(false, Math.max(1, retryAfterSeconds));
        }
    }

    private final StringRedisTemplate redis;
    private final RateLimitMetrics metrics;

    public RateLimiterService(StringRedisTemplate redis, RateLimitMetrics metrics) {
        this.redis = redis;
        this.metrics = metrics;
    }

    public Decision consume(String key, Rule rule) {
        try {
            List<?> result = redis.execute(
                    FIXED_WINDOW_SCRIPT, List.of(key), String.valueOf(rule.window().toSeconds()));
            if (result == null || result.size() < 2) {
                return onRedisFailure(null, rule.failClosed());
            }
            long count = ((Number) result.get(0)).longValue();
            long ttl = ((Number) result.get(1)).longValue();
            return count <= rule.maxAttempts() ? Decision.allow() : Decision.deny(ttl);
        } catch (DataAccessException ex) {
            return onRedisFailure(ex, rule.failClosed());
        }
    }

    public Decision peek(String key, Rule rule) {
        try {
            String value = redis.opsForValue().get(key);
            if (value == null || Long.parseLong(value) < rule.maxAttempts()) {
                return Decision.allow();
            }
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            return Decision.deny(ttl == null ? 1 : ttl);
        } catch (DataAccessException ex) {
            return onRedisFailure(ex, rule.failClosed());
        }
    }

    public void recordAttempt(String key, Rule rule) {
        try {
            redis.execute(FIXED_WINDOW_SCRIPT, List.of(key), String.valueOf(rule.window().toSeconds()));
        } catch (DataAccessException ex) {
            metrics.redisError(false);
            log.error("Failed to record rate limit attempt (best-effort)", ex);
        }
    }

    public void reset(String key) {
        try {
            redis.delete(key);
        } catch (DataAccessException ex) {
            log.error("Failed to reset rate limit key (best-effort)", ex);
        }
    }

    public Decision consumeToken(String key, Bucket bucket, int cost) {
        try {
            List<?> result = redis.execute(
                    TOKEN_BUCKET_SCRIPT, List.of(key),
                    String.valueOf(bucket.capacity()),
                    String.valueOf(bucket.refillTokens()),
                    String.valueOf(bucket.refillPeriod().toMillis()),
                    String.valueOf(cost));
            if (result == null || result.size() < 2) {
                return onRedisFailure(null, bucket.failClosed());
            }
            boolean allowed = ((Number) result.get(0)).longValue() == 1L;
            long retryMs = ((Number) result.get(1)).longValue();
            return allowed ? Decision.allow() : Decision.deny((long) Math.ceil(retryMs / 1000.0));
        } catch (DataAccessException ex) {
            return onRedisFailure(ex, bucket.failClosed());
        }
    }

    private Decision onRedisFailure(Exception ex, boolean failClosed) {
        metrics.redisError(failClosed);
        if (failClosed) {
            log.error("Rate limiter unavailable, rejecting request (fail-closed)", ex);
            throw new RateLimiterUnavailableException(ex);
        }
        log.error("Rate limiter unavailable, allowing request (fail-open)", ex);
        return Decision.allow();
    }

    public boolean tryMarkOnce(String key, Duration ttl) {
        try {
            return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, "1", ttl));
        } catch (DataAccessException ex) {
            log.error("Failed to set one-shot marker (best-effort)", ex);
            return false;
        }
    }
}
