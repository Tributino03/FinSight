package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.AccountType;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.repository.AccountRepository;
import dev.Tributino.FinSight.repository.CategoryRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static dev.Tributino.FinSight.config.ClockConfig.BUSINESS_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class FinancialHistoryIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TokenService tokenService;
    @Autowired private JdbcTemplate jdbc;

    private User user;
    private Account account;
    private Category expense;
    private Category income;
    private String auth;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        user = userRepository.save(new User("History", "history@finsight.dev", "password123"));
        account = accountRepository.save(
                new Account("History Account", AccountType.CHECKING, new BigDecimal("1000.00"), user));
        expense = categoryRepository.save(new Category("History Expense", CategoryType.EXPENSE, user));
        income = categoryRepository.save(new Category("History Income", CategoryType.INCOME, user));
        auth = "Bearer " + tokenService.generateToken(user);
    }

    @Test
    @DisplayName("A later cancellation does not change the balance of earlier dates")
    void cancellationKeepsPastBalance() throws Exception {
        create("debit", expense, "200.00", "2026-01-10T10:00:00").andExpect(status().isCreated());
        cancel(onlyTransactionId()).andExpect(status().isOk());

        balanceAt("2026-01-09").andExpect(jsonPath("$.balance").value(1000.0));
        balanceAt("2026-01-15").andExpect(jsonPath("$.balance").value(800.0));
        balanceAt(LocalDate.now(BUSINESS_ZONE).toString()).andExpect(jsonPath("$.balance").value(1000.0));
    }

    @Test
    @DisplayName("Opening balance plus valid entries equals the current balance")
    void reconciles() throws Exception {
        create("credit", income, "500.00", "2026-03-10T10:00:00").andExpect(status().isCreated());
        create("debit", expense, "300.00", "2026-03-05T10:00:00").andExpect(status().isCreated());

        balanceAt("2026-03-05").andExpect(jsonPath("$.balance").value(700.0));
        balanceAt(LocalDate.now(BUSINESS_ZONE).toString()).andExpect(jsonPath("$.balance").value(1200.0));
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("1200.00");
    }

    @Test
    @DisplayName("An archived account keeps its history and refuses new entries and cancellations")
    void archivedAccount() throws Exception {
        create("debit", expense, "10.00", "2026-01-10T10:00:00").andExpect(status().isCreated());
        Long transactionId = onlyTransactionId();

        perform(delete("/api/accounts/" + account.getId())).andExpect(status().isNoContent());

        create("debit", expense, "10.00", "2026-01-10T10:00:00").andExpect(status().isConflict());
        cancel(transactionId).andExpect(status().isConflict());
        perform(get("/api/accounts")).andExpect(jsonPath("$.length()").value(0));
        perform(get("/api/accounts/" + account.getId())).andExpect(status().isOk());
        assertThat(transactionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A future transaction date is rejected")
    void futureDate() throws Exception {
        String future = LocalDateTime.now(BUSINESS_ZONE).plusHours(1).withNano(0).toString();

        create("debit", expense, "10.00", future).andExpect(status().isBadRequest());
        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    @DisplayName("Lists expose pagination metadata and the account and category ids")
    void paginatedContract() throws Exception {
        for (int i = 0; i < 3; i++) {
            create("debit", expense, "10.00", "2026-01-10T10:00:00").andExpect(status().isCreated());
        }

        perform(get("/api/transactions?size=2"))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].accountId").value(account.getId().intValue()))
                .andExpect(jsonPath("$.content[0].categoryId").value(expense.getId().intValue()));
    }

    @Test
    @DisplayName("Deleting the user removes accounts, transactions and tokens")
    void userDeletionRemovesEverything() throws Exception {
        create("debit", expense, "10.00", "2026-01-10T10:00:00").andExpect(status().isCreated());
        jdbc.update("INSERT INTO password_reset_tokens (user_id, token_hash, expires_at, created_at) "
                + "VALUES (?, 'hash', now(), now())", user.getId());
        perform(delete("/api/accounts/" + account.getId())).andExpect(status().isNoContent());

        perform(delete("/api/users/me")).andExpect(status().isNoContent());

        for (String table : new String[]{"accounts", "idempotency_keys", "password_reset_tokens"}) {
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, user.getId()))
                    .as(table).isZero();
        }
        assertThat(transactionRepository.count()).isZero();
    }

    private ResultActions create(String kind, Category category, String amount, String date) throws Exception {
        return perform(post("/api/transactions/account/" + account.getId()
                + "/category/" + category.getId() + "/" + kind)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"amount": %s, "description": "Lancamento", "transactionDate": "%s", "paymentMethod": "PIX"}
                        """.formatted(amount, date)));
    }

    private ResultActions cancel(Long id) throws Exception {
        return perform(patch("/api/transactions/" + id + "/cancel"));
    }

    private ResultActions balanceAt(String date) throws Exception {
        return perform(get("/api/accounts/" + account.getId() + "/balance?date=" + date))
                .andExpect(status().isOk());
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", auth));
    }

    private Long onlyTransactionId() {
        return transactionRepository.findAll().get(0).getId();
    }
}