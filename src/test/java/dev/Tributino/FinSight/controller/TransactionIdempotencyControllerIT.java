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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static dev.Tributino.FinSight.config.ConcurrencySupport.Outcome;
import static dev.Tributino.FinSight.config.ConcurrencySupport.runConcurrently;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class TransactionIdempotencyControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TokenService tokenService;

    private User user;
    private Account account;
    private Category expenseCategory;
    private Category incomeCategory;
    private String token;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        user = userRepository.save(new User("Test User", "idem@finsight.dev", "password123"));
        account = accountRepository.save(
                new Account("Checking Account", AccountType.CHECKING, new BigDecimal("100.00"), user));
        expenseCategory = categoryRepository.save(new Category("Market", CategoryType.EXPENSE, user));
        incomeCategory = categoryRepository.save(new Category("Salary", CategoryType.INCOME, user));
        token = tokenService.generateToken(user);
    }

    @Test
    @DisplayName("Should create one debit and replay the same response when the same key is sent twice")
    void sameKeyTwiceCreatesOneTransactionAndReplays() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = debitBody("10.00");

        MvcResult first = mockMvc.perform(debitRequest(key, body)).andExpect(status().isCreated()).andReturn();
        MvcResult second = mockMvc.perform(debitRequest(key, body)).andExpect(status().isCreated()).andReturn();

        assertThat(first.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("false");
        assertThat(second.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());

        assertThat(transactionRepository.count()).isEqualTo(1);
        assertThat(currentBalance()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("Should create two debits when different keys are used")
    void differentKeysCreateTwoTransactions() throws Exception {
        String body = debitBody("10.00");

        mockMvc.perform(debitRequest(UUID.randomUUID().toString(), body)).andExpect(status().isCreated());
        mockMvc.perform(debitRequest(UUID.randomUUID().toString(), body)).andExpect(status().isCreated());

        assertThat(transactionRepository.count()).isEqualTo(2);
        assertThat(currentBalance()).isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("Should return 422 when the same key is reused with a different body")
    void sameKeyWithDifferentBodyReturns422() throws Exception {
        String key = UUID.randomUUID().toString();

        mockMvc.perform(debitRequest(key, debitBody("10.00"))).andExpect(status().isCreated());
        mockMvc.perform(debitRequest(key, debitBody("55.00"))).andExpect(status().isUnprocessableEntity());

        assertThat(transactionRepository.count()).isEqualTo(1);
        assertThat(currentBalance()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("Should return 422 when the same key and body are reused on another endpoint (credit)")
    void sameKeyOnAnotherOperationReturns422() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = debitBody("10.00");

        mockMvc.perform(debitRequest(key, body)).andExpect(status().isCreated());
        mockMvc.perform(creditRequest(key, body)).andExpect(status().isUnprocessableEntity());

        assertThat(transactionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should return 400 when the Idempotency-Key header is missing")
    void missingHeaderReturns400() throws Exception {
        mockMvc.perform(post(debitPath())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(debitBody("10.00")))
                .andExpect(status().isBadRequest());

        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    @DisplayName("Should not burn the key when the business rule fails (insufficient balance)")
    void failedBusinessRuleDoesNotBurnTheKey() throws Exception {
        String key = UUID.randomUUID().toString();

        mockMvc.perform(debitRequest(key, debitBody("500.00"))).andExpect(status().isBadRequest());
        assertThat(transactionRepository.count()).isZero();

        mockMvc.perform(debitRequest(key, debitBody("500.00"))).andExpect(status().isBadRequest());
        assertThat(currentBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("Should create exactly one debit for 6 simultaneous requests with the same key")
    void concurrentRequestsWithSameKeyCreateOneTransaction() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = debitBody("10.00");

        List<Outcome<String>> outcomes = runConcurrently(6, () -> {
            MvcResult result = mockMvc.perform(debitRequest(key, body)).andReturn();
            return result.getResponse().getStatus() + ":" + result.getResponse().getHeader("Idempotent-Replayed");
        });

        assertThat(outcomes).allMatch(Outcome::isSuccess);
        assertThat(outcomes).extracting(Outcome::value).containsOnly("201:false", "201:true");
        assertThat(outcomes.stream().filter(outcome -> "201:false".equals(outcome.value()))).hasSize(1);

        assertThat(transactionRepository.count()).isEqualTo(1);
        assertThat(currentBalance()).isEqualByComparingTo("90.00");
    }

    private BigDecimal currentBalance() {
        return accountRepository.findById(account.getId()).orElseThrow().getBalance();
    }

    private String debitPath() {
        return "/api/transactions/account/" + account.getId() + "/category/" + expenseCategory.getId() + "/debit";
    }

    private String creditPath() {
        return "/api/transactions/account/" + account.getId() + "/category/" + incomeCategory.getId() + "/credit";
    }

    private MockHttpServletRequestBuilder debitRequest(String key, String body) {
        return post(debitPath())
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder creditRequest(String key, String body) {
        return post(creditPath())
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String debitBody(String amount) {
        return """
                {"amount": %s, "description": "Compra no mercado", "transactionDate": "2026-01-10T10:00:00", "paymentMethod": "DEBIT_CARD"}
                """.formatted(amount);
    }
}
