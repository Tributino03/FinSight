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
        Bucket general
) {

    /** Contador de janela fixa (autenticação). */
    public record Rule(int maxAttempts, Duration window, boolean failClosed) {
    }

    /** Token bucket (tráfego geral): capacity = burst; refillTokens por refillPeriod = taxa sustentada. */
    public record Bucket(int capacity, int refillTokens, Duration refillPeriod, boolean failClosed) {
    }
}
