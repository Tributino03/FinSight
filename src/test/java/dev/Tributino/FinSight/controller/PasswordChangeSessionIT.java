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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
    @DisplayName("Changing the password with the correct current password revokes ALL sessions")
    void passwordChangeRevokesEverySession() throws Exception {
        String token1 = login(OLD_PASSWORD);
        String token2 = login(OLD_PASSWORD);

        patchMe(token1, Map.of("password", NEW_PASSWORD, "currentPassword", OLD_PASSWORD))
                .andExpect(status().isOk());

        me(token1).andExpect(status().isUnauthorized());
        me(token2).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("After the change, the old password is rejected and the new one issues a working token")
    void newPasswordWorksAndOldDoesNot() throws Exception {
        String token = login(OLD_PASSWORD);
        patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", OLD_PASSWORD))
                .andExpect(status().isOk());

        attemptLogin(OLD_PASSWORD).andExpect(status().isUnauthorized());

        me(login(NEW_PASSWORD)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A stolen token alone cannot change the password: missing current password returns 400")
    void missingCurrentPasswordIsRejected() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("password", NEW_PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect."));

        me(token).andExpect(status().isOk());
        attemptLogin(OLD_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A wrong current password returns 400, changes nothing and keeps the session")
    void wrongCurrentPasswordIsRejected() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", "SenhaErrada@1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect."));

        me(token).andExpect(status().isOk());
        attemptLogin(OLD_PASSWORD).andExpect(status().isOk());
        attemptLogin(NEW_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A wrong current password also blocks the name change sent in the same request")
    void wrongCurrentPasswordBlocksTheWholeRequest() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("name", "Outro Nome", "password", NEW_PASSWORD, "currentPassword", "errada"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.name").value("Teste"));
    }

    @Test
    @DisplayName("Changing only the name needs no current password and keeps the session valid")
    void nameChangeKeepsSession() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("name", "Novo Nome")).andExpect(status().isOk());

        me(token).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A too-short new password returns 400, changes nothing and keeps the session")
    void invalidPasswordChangesNothing() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("password", "curta", "currentPassword", OLD_PASSWORD))
                .andExpect(status().isBadRequest());

        me(token).andExpect(status().isOk());
        attemptLogin(OLD_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A new password over 72 bytes (multibyte) returns 400")
    void oversizedNewPasswordIsRejected() throws Exception {
        String token = login(OLD_PASSWORD);

        patchMe(token, Map.of("password", "é".repeat(40), "currentPassword", OLD_PASSWORD))
                .andExpect(status().isBadRequest());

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