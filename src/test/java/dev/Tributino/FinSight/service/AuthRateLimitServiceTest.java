package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Bucket;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Rule;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthRateLimitService Tests")
class AuthRateLimitServiceTest {

    private static final Rule RULE = new Rule(5, Duration.ofMinutes(15), true);

    @Mock
    private RateLimiterService limiter;

    private SimpleMeterRegistry registry;
    private AuthRateLimitService service;

    @BeforeEach
    void setUp() {
        RateLimitProperties props = new RateLimitProperties(
                RULE, RULE, RULE, RULE, RULE, RULE,
                new Bucket(20, 60, Duration.ofMinutes(1), false));

        registry = new SimpleMeterRegistry();
        service = new AuthRateLimitService(limiter, props, new RateLimitMetrics(registry));
    }

    @Test
    @DisplayName("login: should block by account without consuming the IP counter")
    void shouldBlockByAccountWithoutConsumingIpCounter() {
        when(limiter.peek(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.deny(120));

        assertThatThrownBy(() -> service.checkLogin("10.0.0.1", "user@finsight.dev"))
                .isInstanceOf(TooManyRequestsException.class)
                .satisfies(ex -> assertThat(((TooManyRequestsException) ex).getRetryAfterSeconds()).isEqualTo(120));

        verify(limiter, never()).consume(startsWith("rate:login:ip:"), any());
        assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "login_account").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("login: should block by IP when the account is not blocked")
    void shouldBlockByIp() {
        when(limiter.peek(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.allow());
        when(limiter.consume("rate:login:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(30));

        assertThatThrownBy(() -> service.checkLogin("10.0.0.1", "user@finsight.dev"))
                .isInstanceOf(TooManyRequestsException.class);

        assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "login_ip").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("login: should not throw when both limits allow")
    void shouldAllowWhenWithinLimits() {
        when(limiter.peek(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.allow());
        when(limiter.consume(startsWith("rate:login:ip:"), eq(RULE))).thenReturn(Decision.allow());

        service.checkLogin("10.0.0.1", "user@finsight.dev");
    }

    @Test
    @DisplayName("login: account key must hash and normalize the email (no PII in Redis)")
    void accountKeyIsHashedAndNormalized() {
        when(limiter.peek(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.allow());
        when(limiter.consume(startsWith("rate:login:ip:"), eq(RULE))).thenReturn(Decision.allow());
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

        service.checkLogin("10.0.0.1", "  USER@FinSight.dev ");
        service.checkLogin("10.0.0.2", "user@finsight.dev");

        verify(limiter, org.mockito.Mockito.times(2)).peek(keys.capture(), eq(RULE));
        assertThat(keys.getAllValues().get(0)).isEqualTo(keys.getAllValues().get(1));
        assertThat(keys.getAllValues().get(0)).doesNotContain("finsight").doesNotContain("@");
    }

    @Test
    @DisplayName("login: failure is recorded best-effort and success resets the account counter")
    void shouldRecordFailureAndResetOnSuccess() {
        service.recordLoginFailure("user@finsight.dev");
        service.recordLoginSuccess("user@finsight.dev");

        verify(limiter).recordAttempt(startsWith("rate:login:account:"), eq(RULE));
        verify(limiter).reset(startsWith("rate:login:account:"));
    }

    @Test
    @DisplayName("forgot: should not consume the email counter when the IP is already blocked")
    void forgotShouldStopAtIpLimit() {
        when(limiter.consume("rate:forgot:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(60));

        assertThatThrownBy(() -> service.checkForgotPassword("10.0.0.1", "user@finsight.dev"))
                .isInstanceOf(TooManyRequestsException.class);

        verify(limiter, never()).consume(startsWith("rate:forgot:email:"), any());
    }

    @Test
    @DisplayName("reset: should block after repeated failures from the same IP")
    void resetShouldBlockAfterFailures() {
        when(limiter.peek("rate:reset:fail:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(300));

        assertThatThrownBy(() -> service.checkResetPassword("10.0.0.1"))
                .isInstanceOf(TooManyRequestsException.class);

        verify(limiter, never()).consume(startsWith("rate:reset:ip:"), any());
        assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "reset_failures_ip").counter().count())
                .isEqualTo(1.0);
    }
}
