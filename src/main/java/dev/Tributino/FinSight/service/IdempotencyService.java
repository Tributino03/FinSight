package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.exception.IdempotencyConflictException;
import dev.Tributino.FinSight.exception.IdempotencyKeyReusedException;
import dev.Tributino.FinSight.exception.InternalProcessingException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

@Service
public class IdempotencyService {

    private static final Duration TTL = Duration.ofHours(24);
    private static final Pattern KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_\\-]{16,100}$");

    private static final String INSERT_SQL = """
            INSERT INTO idempotency_keys (user_id, idempotency_key, request_hash, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (user_id, idempotency_key) DO NOTHING
            """;

    public record Result<T>(T body, boolean replayed) {
    }

    private record StoredKey(String requestHash, String responseBody) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public IdempotencyService(JdbcTemplate jdbc, JsonMapper jsonMapper, Clock clock) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public <T> Result<T> execute(Long userId,
                                 String key,
                                 String operation,
                                 Object request,
                                 Class<T> responseType,
                                 Supplier<T> action) {

        validateKey(key);
        String requestHash = sha256(operation + "\n" + toJson(request));
        Instant now = Instant.now(clock);

        jdbc.update(
                "DELETE FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ? AND expires_at < ?",
                userId, key, Timestamp.from(now));

        int inserted = jdbc.update(INSERT_SQL,
                userId, key, requestHash, Timestamp.from(now), Timestamp.from(now.plus(TTL)));

        if (inserted == 0) {
            return replay(userId, key, requestHash, responseType);
        }

        T response = Objects.requireNonNull(action.get(), "idempotent action must return a response");

        jdbc.update(
                "UPDATE idempotency_keys SET response_body = ? WHERE user_id = ? AND idempotency_key = ?",
                toJson(response), userId, key);

        return new Result<>(response, false);
    }

    private <T> Result<T> replay(Long userId, String key, String requestHash, Class<T> responseType) {
        List<StoredKey> rows = jdbc.query(
                "SELECT request_hash, response_body FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ?",
                (rs, i) -> new StoredKey(rs.getString(1), rs.getString(2)),
                userId, key);

        if (rows.isEmpty() || rows.get(0).responseBody() == null) {
            throw new IdempotencyConflictException();
        }

        StoredKey stored = rows.get(0);
        if (!stored.requestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }

        try {
            return new Result<>(jsonMapper.readValue(stored.responseBody(), responseType), true);
        } catch (RuntimeException ex) {
            throw new InternalProcessingException("Could not read stored idempotent response", ex);
        }
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    @Transactional
    public void purgeExpired() {
        jdbc.update("DELETE FROM idempotency_keys WHERE expires_at < ?", Timestamp.from(Instant.now(clock)));
    }

    private void validateKey(String key) {
        if (key == null || !KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be 16-100 characters (letters, digits, '-' or '_'); a UUID is recommended.");
        }
    }

    private String toJson(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (RuntimeException ex) {
            throw new InternalProcessingException("Could not serialize idempotent payload", ex);
        }
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new InternalProcessingException("SHA-256 algorithm not available", ex);
        }
    }
}
