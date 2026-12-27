package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Bucket;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Rule;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthRateLimitService Tests")
class AuthRateLimitServiceTest {

    private static final Rule RULE = new Rule(5, Duration.ofMinutes(15), true);
    private static final Rule REGISTER_RULE = new Rule(10, Duration.ofHours(1), true);
    private static final Rule PASSWORD_CHANGE_RULE = new Rule(3, Duration.ofMinutes(10), true);

    @Mock
    private RateLimiterService limiter;

    private SimpleMeterRegistry registry;
    private AuthRateLimitService service;

    @BeforeEach
    void setUp() {
        RateLimitProperties props = new RateLimitProperties(
                RULE, RULE, RULE, RULE, RULE, RULE, REGISTER_RULE, PASSWORD_CHANGE_RULE,
                new Bucket(20, 60, Duration.ofMinutes(1), false));

        registry = new SimpleMeterRegistry();
        service = new AuthRateLimitService(limiter, props, new RateLimitMetrics(registry));
    }

    private double blocked(String limit) {
        return registry.get("finsight.ratelimit.blocked").tag("limit", limit).counter().count();
    }

    @Nested
    @DisplayName("login")
    class Login {

        @Test
        @DisplayName("should block by IP without consuming the account counter")
        void shouldBlockByIpWithoutConsumingAccountCounter() {
            when(limiter.consume("rate:login:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(30));

            assertThatThrownBy(() -> service.checkLogin("10.0.0.1", "user@finsight.dev"))
                    .isInstanceOf(TooManyRequestsException.class);

            verify(limiter, never()).consume(startsWith("rate:login:account:"), any());
            assertThat(blocked("login_ip")).isEqualTo(1.0);
        }

        @Test
        @DisplayName("should block by account when the IP is allowed")
        void shouldBlockByAccount() {
            when(limiter.consume(startsWith("rate:login:ip:"), eq(RULE))).thenReturn(Decision.allow());
            when(limiter.consume(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.deny(120));

            assertThatThrownBy(() -> service.checkLogin("10.0.0.1", "user@finsight.dev"))
                    .isInstanceOf(TooManyRequestsException.class)
                    .satisfies(ex -> assertThat(((TooManyRequestsException) ex).getRetryAfterSeconds()).isEqualTo(120));

            assertThat(blocked("login_account")).isEqualTo(1.0);
        }

        @Test
        @DisplayName("should consume both counters and not throw when within the limits")
        void shouldAllowWhenWithinLimits() {
            when(limiter.consume(startsWith("rate:login:ip:"), eq(RULE))).thenReturn(Decision.allow());
            when(limiter.consume(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.allow());

            service.checkLogin("10.0.0.1", "user@finsight.dev");

            verify(limiter).consume(startsWith("rate:login:ip:"), eq(RULE));
            verify(limiter).consume(startsWith("rate:login:account:"), eq(RULE));
        }

        @Test
        @DisplayName("account key must hash and normalize the email (no PII in Redis)")
        void accountKeyIsHashedAndNormalized() {
            when(limiter.consume(startsWith("rate:login:ip:"), eq(RULE))).thenReturn(Decision.allow());
            when(limiter.consume(startsWith("rate:login:account:"), eq(RULE))).thenReturn(Decision.allow());
            ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

            service.checkLogin("10.0.0.1", "  USER@FinSight.dev ");
            service.checkLogin("10.0.0.2", "user@finsight.dev");

            verify(limiter, times(4)).consume(keys.capture(), eq(RULE));
            List<String> accountKeys = keys.getAllValues().stream()
                    .filter(key -> key.startsWith("rate:login:account:"))
                    .toList();
            assertThat(accountKeys).hasSize(2);
            assertThat(accountKeys.get(0)).isEqualTo(accountKeys.get(1))
                    .doesNotContain("finsight").doesNotContain("@");
        }

        @Test
        @DisplayName("success resets the account counter")
        void successResetsAccountCounter() {
            service.recordLoginSuccess("user@finsight.dev");

            verify(limiter).reset(startsWith("rate:login:account:"));
        }
    }

    @Nested
    @DisplayName("forgot password")
    class ForgotPassword {

        @Test
        @DisplayName("should not consume the email counter when the IP is already blocked")
        void forgotShouldStopAtIpLimit() {
            when(limiter.consume("rate:forgot:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(60));

            assertThatThrownBy(() -> service.checkForgotPassword("10.0.0.1", "user@finsight.dev"))
                    .isInstanceOf(TooManyRequestsException.class);

            verify(limiter, never()).consume(startsWith("rate:forgot:email:"), any());
        }
    }

    @Nested
    @DisplayName("reset password")
    class ResetPassword {

        @Test
        @DisplayName("should block after repeated failures from the same IP")
        void resetShouldBlockAfterFailures() {
            when(limiter.peek("rate:reset:fail:ip:10.0.0.1", RULE)).thenReturn(Decision.deny(300));

            assertThatThrownBy(() -> service.checkResetPassword("10.0.0.1"))
                    .isInstanceOf(TooManyRequestsException.class);

            verify(limiter, never()).consume(startsWith("rate:reset:ip:"), any());
            assertThat(blocked("reset_failures_ip")).isEqualTo(1.0);
        }
    }

    @Nested
    @DisplayName("register")
    class Register {

        @Test
        @DisplayName("should consume the IP counter and not throw when within the limit")
        void registerShouldAllowWithinLimit() {
            when(limiter.consume("rate:register:ip:10.0.0.1", REGISTER_RULE)).thenReturn(Decision.allow());

            service.checkRegister("10.0.0.1");

            verify(limiter).consume("rate:register:ip:10.0.0.1", REGISTER_RULE);
        }

        @Test
        @DisplayName("should block by IP and count the register_ip metric")
        void registerShouldBlockByIp() {
            when(limiter.consume("rate:register:ip:10.0.0.1", REGISTER_RULE)).thenReturn(Decision.deny(90));

            assertThatThrownBy(() -> service.checkRegister("10.0.0.1"))
                    .isInstanceOf(TooManyRequestsException.class)
                    .satisfies(ex -> assertThat(((TooManyRequestsException) ex).getRetryAfterSeconds()).isEqualTo(90));

            assertThat(blocked("register_ip")).isEqualTo(1.0);
        }
    }

    @Nested
    @DisplayName("password change")
    class PasswordChange {

        private static final String KEY = "rate:pwchange:user:7";

        @Test
        @DisplayName("should block when the attempts are exhausted and count the metric")
        void blocksByUser() {
            when(limiter.consume(KEY, PASSWORD_CHANGE_RULE)).thenReturn(Decision.deny(200));

            assertThatThrownBy(() -> service.checkPasswordChange(7L))
                    .isInstanceOf(TooManyRequestsException.class)
                    .satisfies(ex -> assertThat(((TooManyRequestsException) ex).getRetryAfterSeconds()).isEqualTo(200));

            assertThat(blocked("password_change_user")).isEqualTo(1.0);
        }

        @Test
        @DisplayName("should consume the attempt and not throw while within the limit")
        void allowsWithinLimit() {
            when(limiter.consume(KEY, PASSWORD_CHANGE_RULE)).thenReturn(Decision.allow());

            service.checkPasswordChange(7L);

            verify(limiter).consume(KEY, PASSWORD_CHANGE_RULE);
        }

        @Test
        @DisplayName("success resets the user's counter")
        void resetsOnSuccess() {
            service.recordPasswordChangeSuccess(7L);

            verify(limiter).reset(KEY);
        }

        @Test
        @DisplayName("claims the alert only once per window")
        void alertClaimedOnlyOnce() {
            when(limiter.peek(KEY, PASSWORD_CHANGE_RULE)).thenReturn(Decision.deny(60));
            when(limiter.tryMarkOnce("rate:pwchange:alert:7", PASSWORD_CHANGE_RULE.window())).thenReturn(true, false);

            assertThat(service.claimPasswordChangeAlert(7L)).isTrue();
            assertThat(service.claimPasswordChangeAlert(7L)).isFalse();
        }

        @Test
        @DisplayName("does not claim the alert nor set the marker while attempts remain")
        void notLockedYet() {
            when(limiter.peek(KEY, PASSWORD_CHANGE_RULE)).thenReturn(Decision.allow());

            assertThat(service.claimPasswordChangeAlert(7L)).isFalse();
            verify(limiter, never()).tryMarkOnce(any(), any());
        }

        @Test
        @DisplayName("a Redis outage while checking the counter never turns a 400 into a 503")
        void outageIsSwallowed() {
            when(limiter.peek(any(), any())).thenThrow(new RateLimiterUnavailableException(new RuntimeException("down")));

            assertThat(service.claimPasswordChangeAlert(7L)).isFalse();
        }
    }
}
