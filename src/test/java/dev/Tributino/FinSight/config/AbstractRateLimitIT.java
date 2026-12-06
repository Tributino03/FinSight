package dev.Tributino.FinSight.config;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "app.rate-limit.login-ip.max-attempts=20",
        "app.rate-limit.login-ip.window=15m",
        "app.rate-limit.login-ip.fail-closed=true",
        "app.rate-limit.login-account.max-attempts=5",
        "app.rate-limit.login-account.window=15m",
        "app.rate-limit.login-account.fail-closed=true",
        "app.rate-limit.forgot-ip.max-attempts=10",
        "app.rate-limit.forgot-ip.window=1h",
        "app.rate-limit.forgot-ip.fail-closed=true",
        "app.rate-limit.forgot-email.max-attempts=3",
        "app.rate-limit.forgot-email.window=1h",
        "app.rate-limit.forgot-email.fail-closed=true",
        "app.rate-limit.reset-ip.max-attempts=10",
        "app.rate-limit.reset-ip.window=15m",
        "app.rate-limit.reset-ip.fail-closed=true",
        "app.rate-limit.reset-failures-ip.max-attempts=5",
        "app.rate-limit.reset-failures-ip.window=15m",
        "app.rate-limit.reset-failures-ip.fail-closed=true",
        "app.rate-limit.general.capacity=20",
        "app.rate-limit.general.refill-tokens=60",
        "app.rate-limit.general.refill-period=1h",
        "app.rate-limit.general.fail-closed=false",
        "app.rate-limit.register-ip.max-attempts=10",
        "app.rate-limit.register-ip.window=1h",
        "app.rate-limit.register-ip.fail-closed=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
public abstract class AbstractRateLimitIT {

    @Autowired
    protected StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void flushRedis() {
        stringRedisTemplate.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }
}
