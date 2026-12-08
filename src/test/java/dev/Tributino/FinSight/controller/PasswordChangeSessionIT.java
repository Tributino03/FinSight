package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class PasswordChangeSessionIT {

    private static final String OLD_PASSWORD = "Senha@12345";
    private static final String NEW_PASSWORD = "NovaSenha@678";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper mapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private String email;

    @BeforeEach
    void setUp() {
        email = "patch-" + UUID.randomUUID() + "@finsight.dev";
        userRepository.save(new User("Teste", email, passwordEncoder.encode(OLD_PASSWORD)));
    }

    @Test
    @DisplayName("Changing the password via PATCH /me revokes ALL sessions, including the one that made the change")
    void passwordChangeRevokesEverySession() throws Exception {
        String token1 = login(OLD_PASSWORD);
        String token2 = login(OLD_PASSWORD);

        patchMe(token1, Map.of("password", NEW_PASSWORD)).andExpect(status().isOk());

        me(token1).andExpect(status().isUnauthorized());
        me(token2).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("After the change, the old password is rejected and the new one issues a working token")
    void newPasswordWorksAndOldDoesNot() throws Exception {
        String token = login(OLD_PASSWORD);
        patchMe(token, Map.of("password", NEW_PASSWORD)).andExpect(status().isOk());

        attemptLogin(OLD_PASSWORD).andExpect(status().isUnauthorized());

        String fresh = login(NEW_PASSWORD);
        me(fresh).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Changing only the name keeps the session valid")
    void nameChangeKeepsSession() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("name", "Novo Nome")).andExpect(status().isOk());

        me(token).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A rejected (too short) password changes nothing: 400, session still valid, old password still works")
    void invalidPasswordChangesNothing() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("password", "curta")).andExpect(status().isBadRequest());

        me(token).andExpect(status().isOk());
        attemptLogin(OLD_PASSWORD).andExpect(status().isOk());
    }

    private String login(String password) throws Exception {
        String body = attemptLogin(password).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("token").asText();
    }

    private ResultActions attemptLogin(String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private ResultActions patchMe(String token, Map<String, String> body) throws Exception {
        return mvc.perform(patch("/api/users/me")
                .header("Authorization", "Bearer " + token)
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(body)));
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token));
    }
}