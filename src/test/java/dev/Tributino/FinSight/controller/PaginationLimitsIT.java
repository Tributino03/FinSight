package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.AccountType;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.enums.PaymentMethod;
import dev.Tributino.FinSight.enums.Role;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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
class PaginationLimitsIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TokenService tokenService;

    private Account account;
    private Category category;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        User user = userRepository.save(new User("Pager", "pager@finsight.dev", "password123"));
        User admin = new User("Admin", "admin@finsight.dev", "password123");
        admin.changeRole(Role.ADMIN);
        admin = userRepository.save(admin);

        account = accountRepository.save(
                new Account("Pager Account", AccountType.CHECKING, new BigDecimal("100.00"), user));
        category = categoryRepository.save(new Category("Pager Cat", CategoryType.EXPENSE, user));

        userToken = tokenService.generateToken(user);
        adminToken = tokenService.generateToken(admin);
    }

    @Test
    @DisplayName("size above the maximum is capped at 100")
    void sizeIsCapped() throws Exception {
        seed(List.of(), 105);

        transactions("size=1000").andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(100));
    }

    @Test
    @DisplayName("default page size stays 10")
    void defaultSize() throws Exception {
        seed(List.of(), 15);

        transactions("").andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10));
    }

    @Test
    @DisplayName("sort by an allowed field really orders the result")
    void allowedSortOrders() throws Exception {
        seed(List.of("1.00", "3.00", "2.00"), 0);

        transactions("sort=amount,desc").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(3.0))
                .andExpect(jsonPath("$.content[2].amount").value(1.0));
        transactions("sort=amount").andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(1.0));
    }

    @ParameterizedTest(name = "transactions reject sort={0}")
    @ValueSource(strings = {
            "account.user.password", "account.user.email", "inexistente", "password",
            "amount,sideways", "amount&sort=account.user.password"
    })
    @DisplayName("sort by a field outside the whitelist returns 400 with a fixed message")
    void invalidSortIsRejected(String sort) throws Exception {
        seed(List.of("1.00"), 0);

        transactions("sort=" + sort).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort parameter."))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    @DisplayName("categories reject a sort outside the whitelist")
    void categoriesRejectForbiddenSort() throws Exception {
        mockMvc.perform(get("/api/categories?sort=user.password")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort parameter."));
    }

    @Test
    @DisplayName("the admin user listing rejects a sort outside the whitelist")
    void adminListingRejectsForbiddenSort() throws Exception {
        mockMvc.perform(get("/api/admin/users?sort=password")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort parameter."));
    }

    @Test
    @DisplayName("the admin user listing accepts an allowed sort and caps the page size")
    void adminListingAcceptsAllowedSort() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/admin/users?sort=email,desc&size=1000")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn();

        assertThat(result.getResponse().getStatus())
                .as("response body: %s", result.getResponse().getContentAsString())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("the admin user listing still filters by name and e-mail (case-insensitive)")
    void adminListingFilters() throws Exception {
        mockMvc.perform(get("/api/admin/users?name=PAGER&email=finsight")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].email").value("pager@finsight.dev"));

        mockMvc.perform(get("/api/admin/users?name=ninguem")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    private ResultActions transactions(String query) throws Exception {
        return mockMvc.perform(get("/api/transactions?" + query)
                .header("Authorization", "Bearer " + userToken));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/api/categories", "/api/categories/income", "/api/categories/expense"})
    @DisplayName("category listings accept sort=name and reject sort=amount")
    void categoryListingsUseCategorySortScope(String endpoint) throws Exception {
        mockMvc.perform(get(endpoint + "?sort=name")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());

        mockMvc.perform(get(endpoint + "?sort=amount")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort parameter."));
    }

    private void seed(List<String> amounts, int extra) {
        List<Transaction> all = new ArrayList<>();
        for (String amount : amounts) {
            all.add(transaction(amount));
        }
        for (int i = 0; i < extra; i++) {
            all.add(transaction("1.00"));
        }
        transactionRepository.saveAll(all);
    }

    private Transaction transaction(String amount) {
        return new Transaction(new BigDecimal(amount), "pagination test", TransactionType.DEBIT,
                PaymentMethod.PIX, TransactionStatus.COMPLETED,
                LocalDateTime.of(2026, 1, 10, 10, 0), account, category);
    }
}