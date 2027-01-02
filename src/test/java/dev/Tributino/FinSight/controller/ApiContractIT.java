package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.PasswordResetToken;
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
import dev.Tributino.FinSight.repository.PasswordResetTokenRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class ApiContractIT {

    private static final long MISSING = 999_999L;
    private static final String PASSWORD = "password123";
    private static final String RESET_TOKEN = "contract-reset-token";
    private static final String PAST = "2026-01-10T10:00:00";

    enum Actor { ANONYMOUS, USER, ADMIN }

    record Fixture(Long targetUserId, Long adminId, Long accountId, Long categoryId,
                   Long incomeCategoryId, Long globalCategoryId, Long transactionId) {
    }

    record Scenario(String endpoint, int expected, Actor actor,
                    Function<Fixture, MockHttpServletRequestBuilder> request, String label) {
        @Override
        public String toString() {
            return endpoint + " -> " + expected + " " + label;
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private PasswordResetTokenRepository resetTokenRepository;
    @Autowired private TokenService tokenService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private StringRedisTemplate redis;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private Fixture fixture;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
        userRepository.deleteAll();

        String encoded = passwordEncoder.encode(PASSWORD);
        User user = userRepository.save(new User("Contract User", "user@contract.dev", encoded));
        User target = userRepository.save(new User("Contract Target", "target@contract.dev", encoded));
        User admin = new User("Contract Admin", "admin@contract.dev", encoded);
        admin.changeRole(Role.ADMIN);
        admin = userRepository.save(admin);

        Account account = accountRepository.save(
                new Account("Main account", AccountType.CHECKING, new BigDecimal("100.00"), user));
        Category category = categoryRepository.save(new Category("Groceries", CategoryType.EXPENSE, user));
        Category income = categoryRepository.save(new Category("Paycheck", CategoryType.INCOME, user));
        Category global = categoryRepository.save(new Category("Global contract", CategoryType.EXPENSE, null));
        Transaction transaction = transactionRepository.save(new Transaction(
                new BigDecimal("10.00"), "initial purchase", TransactionType.DEBIT, PaymentMethod.PIX,
                TransactionStatus.COMPLETED, LocalDateTime.parse(PAST), account, category));

        byte[] hash = MessageDigest.getInstance("SHA-256").digest(RESET_TOKEN.getBytes(StandardCharsets.UTF_8));
        resetTokenRepository.save(new PasswordResetToken(
                user, HexFormat.of().formatHex(hash), Instant.now().plusSeconds(600), Instant.now()));

        fixture = new Fixture(target.getId(), admin.getId(), account.getId(), category.getId(),
                income.getId(), global.getId(), transaction.getId());
        userToken = tokenService.generateToken(user);
        adminToken = tokenService.generateToken(admin);
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteAll();
        categoryRepository.deleteById(fixture.globalCategoryId());
    }

    static Stream<Scenario> matrix() {
        return Stream.of(auth(), users(), accounts(), categories(), transactions(), admin())
                .flatMap(Function.identity());
    }

    static Stream<Scenario> scenarios() {
        Stream<Scenario> unauthenticated = matrix()
                .filter(s -> s.expected() < 300 && s.actor() != Actor.ANONYMOUS)
                .map(s -> new Scenario(s.endpoint(), 401, Actor.ANONYMOUS, s.request(), "sem token"));
        Stream<Scenario> forbidden = matrix()
                .filter(s -> s.expected() < 300 && s.actor() == Actor.ADMIN)
                .map(s -> new Scenario(s.endpoint(), 403, Actor.USER, s.request(), "sem papel ADMIN"));
        return Stream.of(matrix(), unauthenticated, forbidden).flatMap(Function.identity());
    }

    private static Stream<Scenario> auth() {
        String login = "POST /api/auth/login";
        String logout = "POST /api/auth/logout";
        String forgot = "POST /api/password/forgot";
        String reset = "POST /api/password/reset";
        return Stream.of(
                anonymous(login, 200, "credenciais válidas",
                        f -> json(post("/api/auth/login"), login("user@contract.dev", PASSWORD))),
                anonymous(login, 400, "corpo vazio", f -> json(post("/api/auth/login"), "{}")),
                anonymous(login, 401, "senha errada",
                        f -> json(post("/api/auth/login"), login("user@contract.dev", "wrong-password"))),
                user(logout, 204, "token válido", f -> post("/api/auth/logout")),
                anonymous(forgot, 200, "e-mail cadastrado",
                        f -> json(post("/api/password/forgot"), "{\"email\":\"user@contract.dev\"}")),
                anonymous(forgot, 400, "e-mail inválido",
                        f -> json(post("/api/password/forgot"), "{\"email\":\"abc\"}")),
                anonymous(reset, 204, "token válido", f -> json(post("/api/password/reset"),
                        "{\"token\":\"" + RESET_TOKEN + "\",\"newPassword\":\"newPassword123\"}")),
                anonymous(reset, 400, "token desconhecido", f -> json(post("/api/password/reset"),
                        "{\"token\":\"unknown\",\"newPassword\":\"newPassword123\"}"))
        );
    }

    private static Stream<Scenario> users() {
        String register = "POST /api/users";
        return Stream.of(
                anonymous(register, 202, "novo cadastro", f -> json(post("/api/users"),
                        "{\"name\":\"New Person\",\"email\":\"new@contract.dev\",\"password\":\"password123\"}")),
                anonymous(register, 400, "senha curta", f -> json(post("/api/users"),
                        "{\"name\":\"New Person\",\"email\":\"new@contract.dev\",\"password\":\"123\"}")),
                user("GET /api/users/me", 200, "perfil", f -> get("/api/users/me")),
                user("PATCH /api/users/me", 200, "novo nome",
                        f -> json(patch("/api/users/me"), "{\"name\":\"Renamed User\"}")),
                user("PATCH /api/users/me", 400, "nome com URL",
                        f -> json(patch("/api/users/me"), "{\"name\":\"www.spam.com\"}")),
                user("DELETE /api/users/me", 204, "própria conta", f -> delete("/api/users/me")),
                asAdmin("DELETE /api/users/me", 409, "admin não se exclui", f -> delete("/api/users/me"))
        );
    }

    private static Stream<Scenario> accounts() {
        String valid = "{\"name\":\"Savings account\",\"accountType\":\"SAVINGS\",\"balance\":50.00}";
        String rename = "{\"newName\":\"Renamed account\"}";
        String byId = "GET /api/accounts/{id}";
        String balance = "GET /api/accounts/{id}/balance";
        String update = "PATCH /api/accounts/{id}";
        String remove = "DELETE /api/accounts/{id}";
        return Stream.of(
                user("GET /api/accounts", 200, "lista", f -> get("/api/accounts")),
                user("POST /api/accounts", 201, "conta válida", f -> json(post("/api/accounts"), valid)),
                user("POST /api/accounts", 400, "saldo negativo", f -> json(post("/api/accounts"),
                        "{\"name\":\"Savings account\",\"accountType\":\"SAVINGS\",\"balance\":-1}")),
                user("POST /api/accounts", 400, "tipo desconhecido", f -> json(post("/api/accounts"),
                        "{\"name\":\"Savings account\",\"accountType\":\"X\",\"balance\":1}")),
                user(byId, 200, "própria", f -> get("/api/accounts/{id}", f.accountId())),
                user(byId, 400, "id não numérico", f -> get("/api/accounts/abc")),
                user(byId, 404, "inexistente", f -> get("/api/accounts/{id}", MISSING)),
                user(balance, 200, "saldo na data",
                        f -> get("/api/accounts/{id}/balance", f.accountId()).param("date", "2026-01-31")),
                user(balance, 400, "sem data", f -> get("/api/accounts/{id}/balance", f.accountId())),
                user(balance, 404, "inexistente",
                        f -> get("/api/accounts/{id}/balance", MISSING).param("date", "2026-01-31")),
                user(update, 200, "renomeia", f -> json(patch("/api/accounts/{id}", f.accountId()), rename)),
                user(update, 400, "nome curto",
                        f -> json(patch("/api/accounts/{id}", f.accountId()), "{\"newName\":\"ab\"}")),
                user(update, 404, "inexistente", f -> json(patch("/api/accounts/{id}", MISSING), rename)),
                user(remove, 204, "arquiva", f -> delete("/api/accounts/{id}", f.accountId())),
                user(remove, 404, "inexistente", f -> delete("/api/accounts/{id}", MISSING))
        );
    }

    private static Stream<Scenario> categories() {
        String valid = "{\"name\":\"Transport\",\"categoryType\":\"EXPENSE\"}";
        String rename = "{\"newName\":\"Renamed category\"}";
        String create = "POST /api/categories";
        String byId = "GET /api/categories/{id}";
        String update = "PATCH /api/categories/{id}";
        String remove = "DELETE /api/categories/{id}";

        Stream<Scenario> lists = Stream.of("/api/categories", "/api/categories/income", "/api/categories/expense")
                .flatMap(path -> Stream.of(
                        user("GET " + path, 200, "lista", f -> get(path)),
                        user("GET " + path, 400, "sort não permitido", f -> get(path).param("sort", "user.password"))));

        Stream<Scenario> others = Stream.of(
                user(create, 201, "categoria válida", f -> json(post("/api/categories"), valid)),
                user(create, 400, "sem tipo",
                        f -> json(post("/api/categories"), "{\"name\":\"Transport\"}")),
                user(byId, 200, "própria", f -> get("/api/categories/{id}", f.categoryId())),
                user(byId, 404, "inexistente", f -> get("/api/categories/{id}", MISSING)),
                user(update, 200, "renomeia", f -> json(patch("/api/categories/{id}", f.categoryId()), rename)),
                user(update, 400, "categoria padrão",
                        f -> json(patch("/api/categories/{id}", f.globalCategoryId()), rename)),
                user(update, 404, "inexistente", f -> json(patch("/api/categories/{id}", MISSING), rename)),
                user(remove, 204, "arquiva", f -> delete("/api/categories/{id}", f.categoryId())),
                user(remove, 400, "categoria padrão", f -> delete("/api/categories/{id}", f.globalCategoryId())),
                user(remove, 404, "inexistente", f -> delete("/api/categories/{id}", MISSING))
        );
        return Stream.concat(lists, others);
    }

    private static Stream<Scenario> transactions() {
        String list = "GET /api/transactions";
        String byId = "GET /api/transactions/{id}";
        String byAccount = "GET /api/transactions/account/{accountId}";
        String filter = "GET /api/transactions/account/{accountId}/filter";
        String byCategory = "GET /api/transactions/category/{categoryId}";
        String byType = "GET /api/transactions/type";
        String debit = "POST /api/transactions/account/{accountId}/category/{categoryId}/debit";
        String credit = "POST /api/transactions/account/{accountId}/category/{categoryId}/credit";
        String update = "PATCH /api/transactions/{id}";
        String cancel = "PATCH /api/transactions/{id}/cancel";
        String description = "{\"newDescription\":\"updated description\"}";

        return Stream.of(
                user(list, 200, "lista", f -> get("/api/transactions")),
                user(list, 400, "sort não permitido", f -> get("/api/transactions").param("sort", "account")),
                user(byId, 200, "própria", f -> get("/api/transactions/{id}", f.transactionId())),
                user(byId, 404, "inexistente", f -> get("/api/transactions/{id}", MISSING)),
                user(byAccount, 200, "por conta", f -> get("/api/transactions/account/{id}", f.accountId())),
                user(byAccount, 404, "conta inexistente", f -> get("/api/transactions/account/{id}", MISSING)),
                user(filter, 200, "período",
                        f -> period(f.accountId(), "2026-01-01T00:00:00", "2026-01-31T23:59:59")),
                user(filter, 400, "período invertido",
                        f -> period(f.accountId(), "2026-02-01T00:00:00", "2026-01-01T00:00:00")),
                user(filter, 404, "conta inexistente",
                        f -> period(MISSING, "2026-01-01T00:00:00", "2026-01-31T23:59:59")),
                user(byCategory, 200, "por categoria",
                        f -> get("/api/transactions/category/{id}", f.categoryId())),
                user(byCategory, 404, "categoria inexistente",
                        f -> get("/api/transactions/category/{id}", MISSING)),
                user(byType, 200, "débitos", f -> get("/api/transactions/type").param("transactionType", "DEBIT")),
                user(byType, 400, "tipo desconhecido",
                        f -> get("/api/transactions/type").param("transactionType", "X")),
                user(debit, 201, "débito", f -> movement("debit", f.accountId(), f.categoryId(), "5.00")),
                user(debit, 400, "saldo insuficiente",
                        f -> movement("debit", f.accountId(), f.categoryId(), "5000.00")),
                user(debit, 404, "conta inexistente",
                        f -> movement("debit", MISSING, f.categoryId(), "5.00")),
                user(credit, 201, "crédito", f -> movement("credit", f.accountId(), f.incomeCategoryId(), "5.00")),
                user(credit, 400, "valor zero", f -> movement("credit", f.accountId(), f.incomeCategoryId(), "0")),
                user(credit, 400, "categoria de despesa",
                        f -> movement("credit", f.accountId(), f.categoryId(), "5.00")),
                user(debit, 400, "categoria de receita",
                        f -> movement("debit", f.accountId(), f.incomeCategoryId(), "5.00")),
                user(credit, 404, "categoria inexistente",
                        f -> movement("credit", f.accountId(), MISSING, "5.00")),
                user(update, 200, "descrição",
                        f -> json(patch("/api/transactions/{id}", f.transactionId()), description)),
                user(update, 400, "descrição curta", f -> json(
                        patch("/api/transactions/{id}", f.transactionId()), "{\"newDescription\":\"ab\"}")),
                user(update, 404, "inexistente",
                        f -> json(patch("/api/transactions/{id}", MISSING), description)),
                user(cancel, 200, "cancela", f -> patch("/api/transactions/{id}/cancel", f.transactionId())),
                user(cancel, 404, "inexistente", f -> patch("/api/transactions/{id}/cancel", MISSING))
        );
    }

    private static Stream<Scenario> admin() {
        String list = "GET /api/admin/users";
        String byId = "GET /api/admin/users/{id}";
        String state = "PATCH /api/admin/users/{id}/status";
        String role = "PATCH /api/admin/users/{id}/role";
        String disable = "{\"enabled\":false}";
        String promote = "{\"role\":\"ADMIN\"}";

        return Stream.of(
                asAdmin(list, 200, "lista", f -> get("/api/admin/users")),
                asAdmin(list, 400, "role inválida", f -> get("/api/admin/users").param("role", "ROOT")),
                asAdmin(list, 400, "sort não permitido", f -> get("/api/admin/users").param("sort", "password")),
                asAdmin(byId, 200, "usuário", f -> get("/api/admin/users/{id}", f.targetUserId())),
                asAdmin(byId, 404, "inexistente", f -> get("/api/admin/users/{id}", MISSING)),
                asAdmin(state, 200, "desativa",
                        f -> json(patch("/api/admin/users/{id}/status", f.targetUserId()), disable)),
                asAdmin(state, 400, "sem campo",
                        f -> json(patch("/api/admin/users/{id}/status", f.targetUserId()), "{}")),
                asAdmin(state, 400, "a própria conta",
                        f -> json(patch("/api/admin/users/{id}/status", f.adminId()), disable)),
                asAdmin(state, 404, "inexistente",
                        f -> json(patch("/api/admin/users/{id}/status", MISSING), disable)),
                asAdmin(role, 200, "promove",
                        f -> json(patch("/api/admin/users/{id}/role", f.targetUserId()), promote)),
                asAdmin(role, 400, "role inválida", f -> json(
                        patch("/api/admin/users/{id}/role", f.targetUserId()), "{\"role\":\"ROOT\"}")),
                asAdmin(role, 400, "a própria conta",
                        f -> json(patch("/api/admin/users/{id}/role", f.adminId()), "{\"role\":\"USER\"}")),
                asAdmin(role, 404, "inexistente",
                        f -> json(patch("/api/admin/users/{id}/role", MISSING), promote))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    @DisplayName("Contrato HTTP")
    void contract(Scenario scenario) throws Exception {
        MockHttpServletRequestBuilder request = scenario.request().apply(fixture);
        if (scenario.actor() != Actor.ANONYMOUS) {
            request.header("Authorization",
                    "Bearer " + (scenario.actor() == Actor.ADMIN ? adminToken : userToken));
        }

        var result = mockMvc.perform(request).andExpect(status().is(scenario.expected()));

        if (scenario.expected() >= 400) {
            result.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(scenario.expected()));
        }
    }

    @Test
    @DisplayName("Todo endpoint mapeado tem caminho feliz e de erro na matriz")
    void everyEndpointIsInTheMatrix() {
        Set<String> mapped = handlerMapping.getHandlerMethods().entrySet().stream()
                .filter(e -> e.getValue().getBeanType().getPackageName().equals(getClass().getPackageName()))
                .flatMap(e -> e.getKey().getMethodsCondition().getMethods().stream()
                        .flatMap(method -> e.getKey().getPatternValues().stream()
                                .map(path -> method.name() + " " + path)))
                .collect(Collectors.toSet());

        assertThat(endpoints(s -> s.expected() < 300)).containsExactlyInAnyOrderElementsOf(mapped);
        assertThat(endpoints(s -> s.expected() >= 400)).containsExactlyInAnyOrderElementsOf(mapped);
    }

    private static Set<String> endpoints(java.util.function.Predicate<Scenario> filter) {
        return scenarios().filter(filter).map(Scenario::endpoint).collect(Collectors.toSet());
    }

    private static Scenario anonymous(String endpoint, int expected, String label,
                                      Function<Fixture, MockHttpServletRequestBuilder> request) {
        return new Scenario(endpoint, expected, Actor.ANONYMOUS, request, label);
    }

    private static Scenario user(String endpoint, int expected, String label,
                                 Function<Fixture, MockHttpServletRequestBuilder> request) {
        return new Scenario(endpoint, expected, Actor.USER, request, label);
    }

    private static Scenario asAdmin(String endpoint, int expected, String label,
                                    Function<Fixture, MockHttpServletRequestBuilder> request) {
        return new Scenario(endpoint, expected, Actor.ADMIN, request, label);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String login(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static MockHttpServletRequestBuilder period(Long accountId, String start, String end) {
        return get("/api/transactions/account/{id}/filter", accountId)
                .param("startDate", start)
                .param("endDate", end);
    }

    private static MockHttpServletRequestBuilder movement(String kind, Long accountId, Long categoryId,
                                                          String amount) {
        String body = "{\"amount\":" + amount + ",\"description\":\"contract movement\","
                + "\"transactionDate\":\"" + PAST + "\",\"paymentMethod\":\"PIX\"}";
        return json(post("/api/transactions/account/{a}/category/{c}/" + kind, accountId, categoryId), body)
                .header("Idempotency-Key", UUID.randomUUID().toString());
    }
}