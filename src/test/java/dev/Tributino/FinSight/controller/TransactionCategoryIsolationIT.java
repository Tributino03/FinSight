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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class TransactionCategoryIsolationIT {

    private static final LocalDateTime DATE = LocalDateTime.of(2026, 1, 10, 10, 0);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TokenService tokenService;

    private Category systemCategory;
    private Category bobPrivateCategory;
    private String aliceToken;
    private String carolToken;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        User alice = userRepository.save(new User("Alice", "alice@finsight.dev", "password123"));
        User bob = userRepository.save(new User("Bob", "bob@finsight.dev", "password123"));
        User carol = userRepository.save(new User("Carol", "carol@finsight.dev", "password123"));

        Account aliceAccount = accountRepository.save(
                new Account("Alice Account", AccountType.CHECKING, new BigDecimal("100.00"), alice));
        Account bobAccount = accountRepository.save(
                new Account("Bob Account", AccountType.CHECKING, new BigDecimal("100.00"), bob));

        systemCategory = categoryRepository.save(new Category("Shared Market", CategoryType.EXPENSE, null));
        bobPrivateCategory = categoryRepository.save(new Category("Bob Private", CategoryType.EXPENSE, bob));

        saveDebit("alice-purchase", aliceAccount, systemCategory);
        saveDebit("bob-secret-purchase", bobAccount, systemCategory);
        saveDebit("bob-private-purchase", bobAccount, bobPrivateCategory);

        aliceToken = tokenService.generateToken(alice);
        carolToken = tokenService.generateToken(carol);
    }

    @Test
    @DisplayName("A system category lists ONLY the logged user's transactions, never other users'")
    void systemCategoryReturnsOnlyOwnTransactions() throws Exception {
        byCategory(systemCategory.getId(), aliceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].description").value("alice-purchase"))
                .andExpect(content().string(not(containsString("bob"))));
    }

    @Test
    @DisplayName("A user with no transactions in a system category gets an empty list, not other users' data")
    void systemCategoryIsEmptyForUserWithoutTransactions() throws Exception {
        byCategory(systemCategory.getId(), carolToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    @DisplayName("Another user's custom category is denied and leaks none of its transactions")
    void anotherUsersCustomCategoryIsDenied() throws Exception {
        byCategory(bobPrivateCategory.getId(), aliceToken)
                .andExpect(status().is4xxClientError())
                .andExpect(content().string(not(containsString("bob-private-purchase"))));
    }

    @Test
    @DisplayName("A nonexistent category returns 404")
    void nonexistentCategoryReturns404() throws Exception {
        byCategory(999_999L, aliceToken).andExpect(status().isNotFound());
    }

    private ResultActions byCategory(Long categoryId, String token) throws Exception {
        return mockMvc.perform(get("/api/transactions/category/" + categoryId)
                .header("Authorization", "Bearer " + token));
    }

    private void saveDebit(String description, Account account, Category category) {
        transactionRepository.save(new Transaction(
                new BigDecimal("10.00"), description, TransactionType.DEBIT, PaymentMethod.PIX,
                TransactionStatus.COMPLETED, DATE, account, category));
    }
}