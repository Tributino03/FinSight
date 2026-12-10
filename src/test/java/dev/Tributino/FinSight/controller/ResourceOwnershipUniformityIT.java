package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.AccountType;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.enums.PaymentMethod;
import dev.Tributino.FinSight.enums.TransactionStatus;
import dev.Tributino.FinSight.enums.TransactionType;
import dev.Tributino.FinSight.repository.AccountRepository;
import dev.Tributino.FinSight.repository.CategoryRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class ResourceOwnershipUniformityIT {

    private static final long MISSING_ID = 999_999L;

    enum Kind { ACCOUNT, CATEGORY, TRANSACTION }

    record Endpoint(String label, Kind kind, HttpMethod method, String path, String body) {
        @Override
        public String toString() {
            return label;
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TokenService tokenService;

    private String aliceToken;
    private Long bobAccountId;
    private Long bobCategoryId;
    private Long bobTransactionId;

    static Stream<Endpoint> endpoints() {
        String name = "{\"newName\": \"Novo nome valido\"}";
        String description = "{\"newDescription\": \"Nova descricao valida\"}";
        return Stream.of(
                new Endpoint("GET account", Kind.ACCOUNT, HttpMethod.GET, "/api/accounts/{id}", null),
                new Endpoint("PATCH account", Kind.ACCOUNT, HttpMethod.PATCH, "/api/accounts/{id}", name),
                new Endpoint("DELETE account", Kind.ACCOUNT, HttpMethod.DELETE, "/api/accounts/{id}", null),
                new Endpoint("GET category", Kind.CATEGORY, HttpMethod.GET, "/api/categories/{id}", null),
                new Endpoint("PATCH category", Kind.CATEGORY, HttpMethod.PATCH, "/api/categories/{id}", name),
                new Endpoint("DELETE category", Kind.CATEGORY, HttpMethod.DELETE, "/api/categories/{id}", null),
                new Endpoint("GET transaction", Kind.TRANSACTION, HttpMethod.GET, "/api/transactions/{id}", null),
                new Endpoint("PATCH transaction description", Kind.TRANSACTION, HttpMethod.PATCH,
                        "/api/transactions/{id}", description),
                new Endpoint("PATCH transaction cancel", Kind.TRANSACTION, HttpMethod.PATCH,
                        "/api/transactions/{id}/cancel", null),
                new Endpoint("GET transactions by account", Kind.ACCOUNT, HttpMethod.GET,
                        "/api/transactions/account/{id}", null),
                new Endpoint("GET transactions by category", Kind.CATEGORY, HttpMethod.GET,
                        "/api/transactions/category/{id}", null)
        );
    }

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        User alice = userRepository.save(new User("Alice", "alice@finsight.dev", "password123"));
        User bob = userRepository.save(new User("Bob", "bob@finsight.dev", "password123"));

        Account bobAccount = accountRepository.save(
                new Account("Bob Account", AccountType.CHECKING, new BigDecimal("100.00"), bob));
        Category bobCategory = categoryRepository.save(new Category("Bob Private", CategoryType.EXPENSE, bob));
        Transaction bobTransaction = transactionRepository.save(new Transaction(
                new BigDecimal("10.00"), "bob purchase", TransactionType.DEBIT, PaymentMethod.PIX,
                TransactionStatus.COMPLETED, LocalDateTime.of(2026, 1, 10, 10, 0), bobAccount, bobCategory));

        bobAccountId = bobAccount.getId();
        bobCategoryId = bobCategory.getId();
        bobTransactionId = bobTransaction.getId();
        aliceToken = tokenService.generateToken(alice);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("Another user's resource is indistinguishable from a nonexistent one (404, same body)")
    void foreignResourceLooksNonexistent(Endpoint endpoint) throws Exception {
        MvcResult foreign = call(endpoint, foreignId(endpoint.kind()));
        MvcResult missing = call(endpoint, MISSING_ID);

        assertThat(missing.getResponse().getStatus()).as("nonexistent id").isEqualTo(404);
        assertThat(foreign.getResponse().getStatus()).as("foreign id").isEqualTo(404);
        assertThat(normalize(foreign.getResponse().getContentAsString()))
                .isEqualTo(normalize(missing.getResponse().getContentAsString()));
    }

    @Test
    @DisplayName("A rejected access leaves the other user's data untouched")
    void foreignAccessDoesNotChangeAnything() throws Exception {
        call(new Endpoint("DELETE account", Kind.ACCOUNT, HttpMethod.DELETE, "/api/accounts/{id}", null),
                bobAccountId);
        call(new Endpoint("cancel", Kind.TRANSACTION, HttpMethod.PATCH,
                "/api/transactions/{id}/cancel", null), bobTransactionId);

        assertThat(accountRepository.findById(bobAccountId)).isPresent();
        assertThat(accountRepository.findById(bobAccountId).orElseThrow().getBalance())
                .isEqualByComparingTo("100.00");
        assertThat(transactionRepository.findById(bobTransactionId).orElseThrow().getTransactionStatus())
                .isEqualTo(TransactionStatus.COMPLETED);
    }

    private Long foreignId(Kind kind) {
        return switch (kind) {
            case ACCOUNT -> bobAccountId;
            case CATEGORY -> bobCategoryId;
            case TRANSACTION -> bobTransactionId;
        };
    }

    private MvcResult call(Endpoint endpoint, Long id) throws Exception {
        var builder = request(endpoint.method(), endpoint.path().replace("{id}", String.valueOf(id)))
                .header("Authorization", "Bearer " + aliceToken);
        if (endpoint.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static String normalize(String json) {
        return json.replaceFirst("\"timestamp\"\\s*:\\s*\"[^\"]+\"", "\"timestamp\":\"<ignored>\"");
    }
}