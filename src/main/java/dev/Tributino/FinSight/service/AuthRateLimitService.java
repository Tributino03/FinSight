package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.exception.InternalProcessingException;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

@Service
public class AuthRateLimitService {

    private final RateLimiterService limiter;
    private final RateLimitProperties props;
    private final RateLimitMetrics metrics;

    public AuthRateLimitService(RateLimiterService limiter, RateLimitProperties props, RateLimitMetrics metrics) {
        this.limiter = limiter;
        this.props = props;
        this.metrics = metrics;
    }

    public void checkRegister(String ip) {
        enforce(limiter.consume("rate:register:ip:" + ip, props.registerIp()), "register_ip");
    }

    public void checkLogin(String ip, String email) {
        enforce(limiter.peek(accountKey(email), props.loginAccount()), "login_account");
        enforce(limiter.consume("rate:login:ip:" + ip, props.loginIp()), "login_ip");
    }

    public void recordLoginFailure(String email) {
        limiter.recordAttempt(accountKey(email), props.loginAccount());
    }

    public void recordLoginSuccess(String email) {
        limiter.reset(accountKey(email));
    }

    public void checkForgotPassword(String ip, String email) {
        enforce(limiter.consume("rate:forgot:ip:" + ip, props.forgotIp()), "forgot_ip");
        enforce(limiter.consume("rate:forgot:email:" + hash(normalize(email)), props.forgotEmail()), "forgot_email");
    }

    public void checkResetPassword(String ip) {
        enforce(limiter.peek(resetFailuresKey(ip), props.resetFailuresIp()), "reset_failures_ip");
        enforce(limiter.consume("rate:reset:ip:" + ip, props.resetIp()), "reset_ip");
    }

    public void recordResetFailure(String ip) {
        limiter.recordAttempt(resetFailuresKey(ip), props.resetFailuresIp());
    }


    private void enforce(Decision decision, String limitName) {
        if (!decision.allowed()) {
            metrics.blocked(limitName);
            throw new TooManyRequestsException(decision.retryAfterSeconds());
        }
    }

    private String accountKey(String email) {
        return "rate:login:account:" + hash(normalize(email));
    }

    private String resetFailuresKey(String ip) {
        return "rate:reset:fail:ip:" + ip;
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new InternalProcessingException("SHA-256 algorithm not available", ex);
        }
    }

    public void checkPasswordChange(Long userId) {
        enforce(limiter.peek(passwordChangeKey(userId), props.passwordChangeUser()), "password_change_user");
    }

    public boolean recordPasswordChangeFailure(Long userId) {
        String key = passwordChangeKey(userId);
        RateLimitProperties.Rule rule = props.passwordChangeUser();

        limiter.recordAttempt(key, rule);

        try {
            if (limiter.peek(key, rule).allowed()) {
                return false;
            }
        } catch (RateLimiterUnavailableException ex) {
            return false;
        }
        return limiter.tryMarkOnce("rate:pwchange:alert:" + userId, rule.window());
    }

    public void recordPasswordChangeSuccess(Long userId) {
        limiter.reset(passwordChangeKey(userId));
    }

    private String passwordChangeKey(Long userId) {
        return "rate:pwchange:user:" + userId;
    }

}
