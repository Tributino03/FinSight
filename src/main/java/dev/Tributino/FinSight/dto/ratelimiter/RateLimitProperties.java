package dev.Tributino.FinSight.dto.ratelimiter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        Rule loginIp,
        Rule loginAccount,
        Rule forgotIp,
        Rule forgotEmail,
        Rule resetIp,
        Rule resetFailuresIp,
        Rule registerIp,
        Rule passwordChangeUser,
        Bucket general
) {
    public record Rule(int maxAttempts, Duration window, boolean failClosed) {}
    public record Bucket(int capacity, int refillTokens, Duration refillPeriod, boolean failClosed) {}
}
