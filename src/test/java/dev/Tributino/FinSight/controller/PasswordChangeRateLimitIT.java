package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordChangeRateLimitIT extends AbstractRateLimitIT {

    private static final String OLD_PASSWORD = "Senha@12345";
    private static final String NEW_PASSWORD = "NovaSenha@678";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper mapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("After 5 wrong current passwords the 6th attempt returns 429 with Retry-After")
    void blocksAfterFiveWrongAttempts() throws Exception {
        String email = createUser();
        String token = login(email, OLD_PASSWORD);

        for (int i = 0; i < 5; i++) {
            wrongAttempt(token).andExpect(status().isBadRequest());
        }

        wrongAttempt(token)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).matches("\\d+"));
    }

    @Test
    @DisplayName("While blocked, even the CORRECT current password is refused and nothing changes")
    void blockedUserCannotChangeEvenWithCorrectPassword() throws Exception {
        String email = createUser();
        String token = login(email, OLD_PASSWORD);
        for (int i = 0; i < 5; i++) {
            wrongAttempt(token);
        }

        patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", OLD_PASSWORD))
                .andExpect(status().isTooManyRequests());

        attemptLogin(email, OLD_PASSWORD).andExpect(status().isOk());
        attemptLogin(email, NEW_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("The limit is per user: blocking one user does not affect another")
    void limitIsPerUser() throws Exception {
        String tokenA = login(createUser(), OLD_PASSWORD);
        String tokenB = login(createUser(), OLD_PASSWORD);
        for (int i = 0; i < 5; i++) {
            wrongAttempt(tokenA);
        }

        wrongAttempt(tokenA).andExpect(status().isTooManyRequests());
        wrongAttempt(tokenB).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A successful change resets the counter")
    void successResetsCounter() throws Exception {
        String email = createUser();
        String token = login(email, OLD_PASSWORD);
        for (int i = 0; i < 4; i++) {
            wrongAttempt(token);
        }

        patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", OLD_PASSWORD))
                .andExpect(status().isOk());

        String fresh = login(email, NEW_PASSWORD);
        for (int i = 0; i < 5; i++) {
            wrongAttempt(fresh).andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("Name-only changes are never limited, even for a blocked user")
    void nameChangeIsNotLimited() throws Exception {
        String token = login(createUser(), OLD_PASSWORD);
        for (int i = 0; i < 5; i++) {
            wrongAttempt(token);
        }

        patchMe(token, Map.of("name", "Novo Nome")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("The 5th wrong attempt sends exactly one alert email; later blocked attempts do not resend")
    void alertEmailIsSentOnlyOnceWhenLockedOut() throws Exception {
        String email = createUser();
        String token = login(email, OLD_PASSWORD);

        for (int i = 0; i < 4; i++) {
            wrongAttempt(token).andExpect(status().isBadRequest());
        }
        verify(emailService, after(300).never()).sendPasswordChangeAlertEmail(any(), any());

        wrongAttempt(token).andExpect(status().isBadRequest());
        verify(emailService, timeout(2000)).sendPasswordChangeAlertEmail(eq(email), eq("Teste"));

        wrongAttempt(token).andExpect(status().isTooManyRequests());
        wrongAttempt(token).andExpect(status().isTooManyRequests());
        verify(emailService, after(300).times(1)).sendPasswordChangeAlertEmail(any(), any());
    }

    private String createUser() {
        String email = "rl-" + UUID.randomUUID() + "@finsight.dev";
        userRepository.save(new User("Teste", email, passwordEncoder.encode(OLD_PASSWORD)));
        return email;
    }

    private ResultActions wrongAttempt(String token) throws Exception {
        return patchMe(token, Map.of("password", NEW_PASSWORD, "currentPassword", "SenhaErrada@1"));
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
}