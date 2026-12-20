package dev.Tributino.FinSight.security;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserRateLimitFilterIT extends AbstractRateLimitIT {

    private static final String PROTECTED_URL = "/api/accounts";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    private String tokenAlice;
    private String tokenBob;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tokenAlice = tokenFor(userRepository.save(new User("Alice", uniqueEmail(), "password123")));
        tokenBob = tokenFor(userRepository.save(new User("Bob", uniqueEmail(), "password123")));
    }

    @Test
    @DisplayName("Should allow a burst of 20 requests, then return 429 with Retry-After and the standard error body")
    void limitsAuthenticatedUserAfterBurst() throws Exception {
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenAlice)))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenAlice)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).matches("\\d+"));
    }

    @Test
    @DisplayName("Should isolate users: exhausting Alice's bucket must not affect Bob")
    void usersAreIsolated() throws Exception {
        for (int i = 0; i < 21; i++) {
            mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenAlice)));
        }

        mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenBob)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Should never return 429 to unauthenticated requests (they get 401)")
    void unauthenticatedRequestsAreNotCountedByTheUserBucket() throws Exception {
        for (int i = 0; i < 25; i++) {
            mockMvc.perform(get(PROTECTED_URL)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("Should not consume tokens on CORS preflight (OPTIONS)")
    void preflightIsNotLimited() throws Exception {
        for (int i = 0; i < 25; i++) {
            mockMvc.perform(options(PROTECTED_URL).header("Authorization", bearer(tokenAlice)))
                    .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(429));
        }

        mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenAlice)))
                .andExpect(status().isOk());
    }

    private String tokenFor(User user) {
        return tokenService.generateToken(user);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@finsight.test";
    }
}
