package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.PasswordResetTokenRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static dev.Tributino.FinSight.config.ConcurrencySupport.runConcurrently;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionHardeningIT extends AbstractRateLimitIT {

    private static final String PASSWORD = "Senha@12345";
    private static final String NEW_PASSWORD = "NovaSenha@678";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper mapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordResetTokenRepository tokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @AfterEach
    void cleanResetTokens() {
        tokenRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("20 trocas erradas simultâneas: 5x 400, 15x 429 e 1 e-mail")
    void concurrentPasswordChange() throws Exception {
        String email = createUser().getEmail();
        String token = login(email, PASSWORD);

        var statuses = runConcurrently(20, () -> patchMe(token,
                Map.of("password", NEW_PASSWORD, "currentPassword", "SenhaErrada@1"))
                .andReturn().getResponse().getStatus())
                .stream().map(o -> o.value()).toList();

        assertThat(statuses).hasSize(20);
        assertThat(statuses).filteredOn(s -> s == 400).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(15);
        verify(emailService, times(1)).sendPasswordChangeAlertEmail(eq(email), any());
    }

    @Test
    @DisplayName("20 logins errados simultâneos: 5x 401 e 15x 429")
    void concurrentLogin() throws Exception {
        String email = createUser().getEmail();

        var statuses = runConcurrently(20, () -> attemptLogin(email, "SenhaErrada@1")
                .andReturn().getResponse().getStatus())
                .stream().map(o -> o.value()).toList();

        assertThat(statuses).hasSize(20);
        assertThat(statuses).filteredOn(s -> s == 401).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(15);
    }

    @Test
    @DisplayName("Token de conta excluída não autentica a conta recriada com o mesmo e-mail")
    void oldTokenDoesNotAuthenticateRecreatedAccount() throws Exception {
        User first = createUser();
        String oldToken = login(first.getEmail(), PASSWORD);

        mvc.perform(delete("/api/users/me").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isNoContent());
        User second = userRepository.save(
                new User("Teste", first.getEmail(), passwordEncoder.encode(PASSWORD)));

        assertThat(second.getId()).isNotEqualTo(first.getId());
        me(oldToken).andExpect(status().isUnauthorized());
        me(login(first.getEmail(), PASSWORD)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Link de reset pendente falha depois da troca de senha")
    void pendingResetIsInvalidatedByPasswordChange() throws Exception {
        String email = createUser().getEmail();
        String token = login(email, PASSWORD);

        mvc.perform(post("/api/password/forgot").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk());
        ArgumentCaptor<String> resetToken = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(2000)).sendPasswordResetEmail(eq(email), resetToken.capture(), any());

        patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", PASSWORD))
                .andExpect(status().isOk());

        mvc.perform(post("/api/password/reset").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("token", resetToken.getValue(), "newPassword", "Outra@Senha999"))))
                .andExpect(status().isBadRequest());
        attemptLogin(email, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Nome com URL é rejeitado no cadastro e na edição")
    void nameWithUrlIsRejected() throws Exception {
        for (String name : new String[]{"http://golpe.com", "www.golpe.com", "Acesse golpe.com.br"}) {
            mvc.perform(post("/api/users").contentType(APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "name", name, "email", "url@finsight.dev", "password", PASSWORD))))
                    .andExpect(status().isBadRequest());
        }

        String token = login(createUser().getEmail(), PASSWORD);
        patchMe(token, Map.of("name", "golpe.com")).andExpect(status().isBadRequest());
        patchMe(token, Map.of("name", "J. R. da Silva Jr.")).andExpect(status().isOk());
    }

    private User createUser() {
        String email = "sh-" + UUID.randomUUID() + "@finsight.dev";
        return userRepository.save(new User("Teste", email, passwordEncoder.encode(PASSWORD)));
    }

    private String login(String email, String password) throws Exception {
        String body = attemptLogin(email, password).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("token").asText();
    }

    private ResultActions attemptLogin(String email, String password) throws Exception {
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
