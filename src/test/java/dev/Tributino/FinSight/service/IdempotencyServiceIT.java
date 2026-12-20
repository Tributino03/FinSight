package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.exception.IdempotencyKeyReusedException;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.IdempotencyService.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.Tributino.FinSight.config.ConcurrencySupport.Outcome;
import static dev.Tributino.FinSight.config.ConcurrencySupport.runConcurrently;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class IdempotencyServiceIT {

    record Payload(String account, long cents) {
    }

    record Receipt(String id) {
    }

    private static final String KEY = "11111111-1111-1111-1111-111111111111";
    private static final String OPERATION = "DEBIT:1:1";

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    private User user1;
    private User user2;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll(); // cascade limpa idempotency_keys

        user1 = userRepository.save(new User("User One", "one@finsight.dev", "password123"));
        user2 = userRepository.save(new User("User Two", "two@finsight.dev", "password123"));
    }

    @Test
    @DisplayName("Should execute once and replay the stored response for the same key, operation and payload")
    void sameKeyExecutesOnceAndReplays() {
        AtomicInteger executions = new AtomicInteger();
        Payload payload = new Payload("acc-1", 1000);

        Result<Receipt> first = idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                () -> new Receipt("tx-" + executions.incrementAndGet()));
        Result<Receipt> second = idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                () -> new Receipt("tx-" + executions.incrementAndGet()));

        assertThat(executions).hasValue(1);
        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.body()).isEqualTo(first.body());
    }

    @Test
    @DisplayName("Should reject the same key with a different payload")
    void sameKeyWithDifferentPayloadIsRejected() {
        idempotencyService.execute(user1.getId(), KEY, OPERATION, new Payload("acc-1", 1000), Receipt.class,
                () -> new Receipt("tx-1"));

        assertThatThrownBy(() -> idempotencyService.execute(user1.getId(), KEY, OPERATION,
                new Payload("acc-1", 9999), Receipt.class, () -> new Receipt("tx-2")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    @DisplayName("Should reject the same key and payload used for a different operation (e.g. another account)")
    void sameKeyWithDifferentOperationIsRejected() {
        Payload payload = new Payload("acc-1", 1000);
        idempotencyService.execute(user1.getId(), KEY, "DEBIT:1:1", payload, Receipt.class,
                () -> new Receipt("tx-1"));

        assertThatThrownBy(() -> idempotencyService.execute(user1.getId(), KEY, "DEBIT:2:1",
                payload, Receipt.class, () -> new Receipt("tx-2")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    @DisplayName("Should execute the action exactly once for simultaneous requests with the same key")
    void concurrentRequestsWithSameKeyExecuteOnce() throws Exception {
        AtomicInteger executions = new AtomicInteger();
        Payload payload = new Payload("acc-1", 1000);

        List<Outcome<Result<Receipt>>> outcomes = runConcurrently(8, () ->
                idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                        () -> new Receipt("tx-" + executions.incrementAndGet())));

        assertThat(outcomes).allMatch(Outcome::isSuccess);
        assertThat(executions).hasValue(1);
        assertThat(outcomes).extracting(outcome -> outcome.value().body().id()).containsOnly("tx-1");
        assertThat(outcomes.stream().filter(outcome -> outcome.value().replayed())).hasSize(7);
    }

    @Test
    @DisplayName("Should roll back the key when the action fails, so the client can retry")
    void failedActionRollsBackTheKey() {
        Payload payload = new Payload("acc-1", 1000);

        assertThatThrownBy(() -> idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                () -> {
                    throw new IllegalStateException("boom");
                }))
                .isInstanceOf(IllegalStateException.class);

        Result<Receipt> retry = idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                () -> new Receipt("tx-ok"));

        assertThat(retry.replayed()).isFalse();
        assertThat(retry.body().id()).isEqualTo("tx-ok");
    }

    @Test
    @DisplayName("Should keep the same key independent between different users")
    void sameKeyForDifferentUsersIsIndependent() {
        Payload payload = new Payload("acc-1", 1000);

        Result<Receipt> forUser1 = idempotencyService.execute(user1.getId(), KEY, OPERATION, payload,
                Receipt.class, () -> new Receipt("tx-u1"));
        Result<Receipt> forUser2 = idempotencyService.execute(user2.getId(), KEY, OPERATION, payload,
                Receipt.class, () -> new Receipt("tx-u2"));

        assertThat(forUser1.replayed()).isFalse();
        assertThat(forUser2.replayed()).isFalse();
        assertThat(forUser2.body().id()).isEqualTo("tx-u2");
    }

    @Test
    @DisplayName("Should allow reusing a key after it expires")
    void expiredKeyCanBeReused() {
        Payload payload = new Payload("acc-1", 1000);
        idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class, () -> new Receipt("tx-old"));

        jdbcTemplate.update("UPDATE idempotency_keys SET expires_at = now() - interval '1 minute'");

        Result<Receipt> again = idempotencyService.execute(user1.getId(), KEY, OPERATION, payload, Receipt.class,
                () -> new Receipt("tx-new"));

        assertThat(again.replayed()).isFalse();
        assertThat(again.body().id()).isEqualTo("tx-new");
    }

    @Test
    @DisplayName("Should reject a malformed key")
    void malformedKeyIsRejected() {
        assertThatThrownBy(() -> idempotencyService.execute(user1.getId(), "curta", OPERATION,
                new Payload("a", 1), Receipt.class, () -> new Receipt("x")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
