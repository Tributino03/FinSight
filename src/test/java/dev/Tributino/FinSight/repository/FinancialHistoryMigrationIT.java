package dev.Tributino.FinSight.repository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialHistoryMigrationIT {

    @Test
    @DisplayName("V17 derives the opening balance from existing data and invents no cancellation date")
    void migratesExistingData() {
        try (var postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:17-alpine"))) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            Flyway.configure().dataSource(dataSource).target("16").load().migrate();

            Long userId = jdbc.queryForObject("INSERT INTO users (name, email, password, role, enabled) "
                    + "VALUES ('Old', 'old@finsight.dev', 'hash', 'USER', TRUE) RETURNING id", Long.class);
            Long accountId = jdbc.queryForObject("INSERT INTO accounts (name, account_type, balance, user_id) "
                    + "VALUES ('Old Account', 'CHECKING', 1300.00, ?) RETURNING id", Long.class, userId);
            Long categoryId = jdbc.queryForObject("INSERT INTO categories (name, category_type) "
                    + "VALUES ('Old Category', 'EXPENSE') RETURNING id", Long.class);
            insert(jdbc, "CREDIT", "COMPLETED", "500.00", accountId, categoryId);
            insert(jdbc, "DEBIT", "COMPLETED", "200.00", accountId, categoryId);
            insert(jdbc, "DEBIT", "CANCELLED", "999.00", accountId, categoryId);

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertThat(jdbc.queryForObject("SELECT opening_balance FROM accounts WHERE id = ?",
                    BigDecimal.class, accountId)).isEqualByComparingTo("1000.00");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions WHERE cancelled_at IS NOT NULL",
                    Long.class)).isZero();
        }
    }

    private void insert(JdbcTemplate jdbc, String type, String status, String amount,
                        Long accountId, Long categoryId) {
        jdbc.update("INSERT INTO transactions (amount, description, transaction_type, payment_method, "
                        + "transaction_status, transaction_date, account_id, category_id) "
                        + "VALUES (?, 'old', ?, 'PIX', ?, now(), ?, ?)",
                new BigDecimal(amount), type, status, accountId, categoryId);
    }
}