package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthRateLimitControllerIT extends AbstractRateLimitIT {

    private static final String LOGIN_ENDPOINT = "/api/auth/login";
    private static final String FORGOT_ENDPOINT = "/api/password/forgot";
    private static final String RESET_ENDPOINT = "/api/password/reset";
    private static final String REGISTER_ENDPOINT = "/api/users";

    @Autowired
    private MockMvc mockMvc;

    @Nested
    @DisplayName("POST /api/auth/login")
    class Login {

        @Test
        @DisplayName("Should return 429 with Retry-After after 5 failed attempts for the same account")
        void blocksAccountAfterFiveFailures() throws Exception {
            for (int i = 0; i < 5; i++) {
                login("vitima@finsight.dev", "10.0.0.1").andExpect(status().isUnauthorized());
            }

            login("vitima@finsight.dev", "10.0.0.1")
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.status").value(429))
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After"))
                            .matches("\\d+"));
        }

        @Test
        @DisplayName("Should apply the account limit across different IPs")
        void accountLimitAppliesAcrossDifferentIps() throws Exception {
            for (int i = 1; i <= 5; i++) {
                login("vitima@finsight.dev", "10.0.1." + i).andExpect(status().isUnauthorized());
            }

            login("vitima@finsight.dev", "10.0.1.99").andExpect(status().isTooManyRequests());
        }

        @Test
        @DisplayName("Should apply the IP limit across different accounts without affecting other IPs")
        void ipLimitAppliesAcrossDifferentAccounts() throws Exception {
            for (int i = 1; i <= 20; i++) {
                login("user" + i + "@finsight.dev", "10.0.2.1").andExpect(status().isUnauthorized());
            }

            login("user21@finsight.dev", "10.0.2.1").andExpect(status().isTooManyRequests());
            login("user22@finsight.dev", "10.0.2.2").andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Should treat uppercase and lowercase emails as the same account")
        void normalizesEmailForTheAccountLimit() throws Exception {
            for (int i = 0; i < 5; i++) {
                login("VITIMA@FinSight.dev", "10.0.3." + (i + 1)).andExpect(status().isUnauthorized());
            }

            login("vitima@finsight.dev", "10.0.3.99").andExpect(status().isTooManyRequests());
        }
    }

    @Nested
    @DisplayName("POST /api/password/forgot")
    class Forgot {

        @Test
        @DisplayName("Should limit by email even when the email does not exist (no user enumeration)")
        void limitsPerEmailEvenForUnknownEmails() throws Exception {
            for (int i = 0; i < 3; i++) {
                forgot("naoexiste@finsight.dev", "10.0.4.1").andExpect(status().isOk());
            }

            forgot("naoexiste@finsight.dev", "10.0.4.1").andExpect(status().isTooManyRequests());
        }

        @Test
        @DisplayName("Should limit by IP across different emails")
        void limitsPerIp() throws Exception {
            for (int i = 1; i <= 10; i++) {
                forgot("pessoa" + i + "@finsight.dev", "10.0.5.1").andExpect(status().isOk());
            }

            forgot("pessoa11@finsight.dev", "10.0.5.1").andExpect(status().isTooManyRequests());
        }
    }

    @Nested
    @DisplayName("POST /api/password/reset")
    class Reset {

        @Test
        @DisplayName("Should return 429 after repeated invalid tokens from the same IP")
        void blocksAfterRepeatedInvalidTokens() throws Exception {
            for (int i = 0; i < 5; i++) {
                reset("token-invalido-" + i, "10.0.6.1").andExpect(status().isBadRequest());
            }

            reset("token-invalido-5", "10.0.6.1")
                    .andExpect(status().isTooManyRequests())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After")).isNotNull());
        }
    }

    @Nested
    @DisplayName("POST /api/users")
    class Register {

        @Test
        @DisplayName("Should return 429 with Retry-After after 10 attempts from the same IP")
        void blocksAfterTenAttemptsFromSameIp() throws Exception {
            for (int i = 1; i <= 10; i++) {
                register("novo" + i + "@finsight.dev", "10.0.7.1").andExpect(status().isCreated());
            }

            register("novo11@finsight.dev", "10.0.7.1")
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.status").value(429))
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Retry-After"))
                            .matches("\\d+"));
        }

        @Test
        @DisplayName("Should block by IP across different emails without affecting other IPs")
        void ipLimitDoesNotAffectOtherIps() throws Exception {
            for (int i = 1; i <= 10; i++) {
                register("bot" + i + "@finsight.dev", "10.0.8.1").andExpect(status().isCreated());
            }

            register("bot11@finsight.dev", "10.0.8.1").andExpect(status().isTooManyRequests());
            register("humano@finsight.dev", "10.0.8.2").andExpect(status().isCreated());
        }

        @Test
        @DisplayName("Should also count attempts that fail (e.g. duplicated email)")
        void countsFailedAttemptsToo() throws Exception {
            register("dup@finsight.dev", "10.0.9.1").andExpect(status().isCreated());
            for (int i = 0; i < 9; i++) {
                register("dup@finsight.dev", "10.0.9.1").andExpect(status().isBadRequest());
            }

            register("dup@finsight.dev", "10.0.9.1").andExpect(status().isTooManyRequests());
        }
    }

    private ResultActions register(String email, String ip) throws Exception {
        return send(REGISTER_ENDPOINT, ip, """
            {"name": "Fulano", "email": "%s", "password": "Senha@2026"}
            """.formatted(email));
    }

    private ResultActions login(String email, String ip) throws Exception {
        return send(LOGIN_ENDPOINT, ip, """
                {"email": "%s", "password": "SenhaErrada@2026"}
                """.formatted(email));
    }

    private ResultActions forgot(String email, String ip) throws Exception {
        return send(FORGOT_ENDPOINT, ip, """
                {"email": "%s"}
                """.formatted(email));
    }

    private ResultActions reset(String token, String ip) throws Exception {
        return send(RESET_ENDPOINT, ip, """
                {"token": "%s", "newPassword": "NewPassword@2026"}
                """.formatted(token));
    }

    private ResultActions send(String url, String ip, String json) throws Exception {
        return mockMvc.perform(post(url)
                .with(remoteAddr(ip))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static RequestPostProcessor remoteAddr(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
