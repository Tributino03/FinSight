package dev.Tributino.FinSight.security;

import tools.jackson.databind.json.JsonMapper;
import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.event.PasswordResetRequestedEvent;
import dev.Tributino.FinSight.repository.PasswordResetTokenRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@RecordApplicationEvents
class TokenInvalidationIT {

    private static final String EMAIL = "jwt-test@finsight.dev";
    private static final String PASSWORD = "Senha@12345";
    private static final String NEW_PASSWORD = "NovaSenha@678";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper mapper;
    @Autowired private ApplicationEvents events;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordResetTokenRepository passwordResetTokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private StringRedisTemplate redisTemplate;

    @BeforeEach
    void setUp() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();

        passwordResetTokenRepository.deleteAll();
        userRepository.deleteAll();

        userRepository.save(new User("Teste", EMAIL, passwordEncoder.encode(PASSWORD)));
    }

    @Test
    @DisplayName("Logout should revoke only the current session token")
    void logoutShouldRevokeOnlyCurrentToken() throws Exception {
        String token1 = login(PASSWORD);
        String token2 = login(PASSWORD);

        assertAuthorized(token1);
        assertAuthorized(token2);

        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token1))
                .andExpect(status().isNoContent());

        assertRejected(token1);
        assertAuthorized(token2);
    }

    @Test
    @DisplayName("Password reset should reject all old tokens and new login should work")
    void passwordResetShouldRejectAllOldTokens() throws Exception {
        String token1 = login(PASSWORD);
        String token2 = login(PASSWORD);

        mvc.perform(post("/api/password/forgot")
                        .contentType(APPLICATION_JSON)
                        .content(json(Map.of("email", EMAIL))))
                .andExpect(status().isOk());

        String rawToken = events.stream(PasswordResetRequestedEvent.class)
                .findFirst()
                .orElseThrow()
                .rawToken();

        mvc.perform(post("/api/password/reset")
                        .contentType(APPLICATION_JSON)
                        .content(json(Map.of("token", rawToken, "newPassword", NEW_PASSWORD))))
                .andExpect(status().isNoContent());

        assertRejected(token1);
        assertRejected(token2);

        String token3 = login(NEW_PASSWORD);
        assertAuthorized(token3);
    }

    private String login(String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login")
                        .contentType(APPLICATION_JSON)
                        .content(json(Map.of("email", EMAIL, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("token").asText();
    }

    private void assertAuthorized(String token) throws Exception {
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private void assertRejected(String token) throws Exception {
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private String json(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }
}