package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.AbstractRateLimitIT;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserControllerIT extends AbstractRateLimitIT {

    private static final String USERS_ENDPOINT = "/api/users";
    private static final String LOGIN_ENDPOINT = "/api/auth/login";
    private static final String GENERIC_MESSAGE =
            "If the email can be registered, you will receive instructions shortly.";
    private static final String NAME = "Fulano";
    private static final String PASSWORD = "Senha@2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    static Stream<Arguments> invalidRegistrations() {
        String email = "valido@finsight.dev";
        return Stream.of(
                Arguments.of("blank name", "   ", email, PASSWORD),
                Arguments.of("name too short", "A", email, PASSWORD),
                Arguments.of("name too long", "a".repeat(101), email, PASSWORD),
                Arguments.of("blank email", NAME, "   ", PASSWORD),
                Arguments.of("malformed email", NAME, "email-invalido", PASSWORD),
                Arguments.of("blank password", NAME, email, "   "),
                Arguments.of("password too short", NAME, email, "Abc@123")
        );
    }

    @Nested
    @DisplayName("POST /api/users with a new email")
    class NewEmail {

        @Test
        @DisplayName("Should return 202 with the generic message and expose no account data")
        void returns202WithGenericMessage() throws Exception {
            register(NAME, uniqueEmail(), PASSWORD)
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.message").value(GENERIC_MESSAGE))
                    .andExpect(jsonPath("$.id").doesNotExist())
                    .andExpect(jsonPath("$.email").doesNotExist())
                    .andExpect(jsonPath("$.password").doesNotExist());
        }

        @Test
        @DisplayName("Should persist the user with a normalized email and a hashed password")
        void persistsUserWithNormalizedEmailAndHashedPassword() throws Exception {
            String email = uniqueEmail();

            register(NAME, email.toUpperCase(Locale.ROOT), PASSWORD).andExpect(status().isAccepted());

            User saved = userRepository.findByEmail(email).orElseThrow();
            assertThat(saved.getName()).isEqualTo(NAME);
            assertThat(saved.getPassword()).isNotEqualTo(PASSWORD);
            assertThat(passwordEncoder.matches(PASSWORD, saved.getPassword())).isTrue();
        }

        @Test
        @DisplayName("Should send the welcome email and no account-exists notice")
        void sendsOnlyWelcomeEmail() throws Exception {
            String email = uniqueEmail();

            register(NAME, email, PASSWORD).andExpect(status().isAccepted());

            verify(emailService).sendWelcomeEmail(email, NAME);
            verify(emailService, never()).sendAccountAlreadyExistsEmail(any());
        }

        @Test
        @DisplayName("Should allow login with the registered credentials")
        void allowsLoginAfterRegistration() throws Exception {
            String email = uniqueEmail();
            register(NAME, email, PASSWORD).andExpect(status().isAccepted());

            login(email, PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("Should still return 202 when the welcome email fails")
        void returns202WhenWelcomeEmailFails() throws Exception {
            doThrow(new IllegalStateException("SMTP down"))
                    .when(emailService).sendWelcomeEmail(any(), any());

            register(NAME, uniqueEmail(), PASSWORD).andExpect(status().isAccepted());
        }
    }

    @Nested
    @DisplayName("POST /api/users with an already registered email")
    class ExistingEmail {

        @Test
        @DisplayName("Should return the same status and body as for a new email")
        void returnsIdenticalResponseForNewAndExistingEmails() throws Exception {
            String email = uniqueEmail();

            MvcResult newResult = register(NAME, email, PASSWORD)
                    .andExpect(status().isAccepted())
                    .andReturn();
            MvcResult existingResult = register(NAME, email, PASSWORD)
                    .andExpect(status().isAccepted())
                    .andReturn();

            assertThat(existingResult.getResponse().getStatus())
                    .isEqualTo(newResult.getResponse().getStatus());
            assertThat(existingResult.getResponse().getContentAsString())
                    .isEqualTo(newResult.getResponse().getContentAsString());
        }

        @Test
        @DisplayName("Should not overwrite the existing account's name or password")
        void doesNotOverwriteExistingAccount() throws Exception {
            String email = uniqueEmail();
            register("Original", email, PASSWORD).andExpect(status().isAccepted());

            register("Atacante", email, "OutraSenha@2026").andExpect(status().isAccepted());

            assertThat(userRepository.findByEmail(email).orElseThrow().getName()).isEqualTo("Original");
            login(email, PASSWORD).andExpect(status().isOk());
            login(email, "OutraSenha@2026").andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Should notify the owner and not send a second welcome email")
        void notifiesOwnerOnly() throws Exception {
            String email = uniqueEmail();
            register(NAME, email, PASSWORD).andExpect(status().isAccepted());

            register(NAME, email, PASSWORD).andExpect(status().isAccepted());

            verify(emailService, times(1)).sendWelcomeEmail(eq(email), any());
            verify(emailService, times(1)).sendAccountAlreadyExistsEmail(email);
        }

        @Test
        @DisplayName("Should treat an uppercase variant of the email as the same account")
        void treatsCaseVariantAsSameAccount() throws Exception {
            String email = uniqueEmail();
            register(NAME, email, PASSWORD).andExpect(status().isAccepted());

            register(NAME, email.toUpperCase(Locale.ROOT), PASSWORD).andExpect(status().isAccepted());

            verify(emailService).sendAccountAlreadyExistsEmail(email);
        }

        @Test
        @DisplayName("Should still return 202 when the account-exists notice fails")
        void returns202WhenNoticeFails() throws Exception {
            String email = uniqueEmail();
            register(NAME, email, PASSWORD).andExpect(status().isAccepted());
            doThrow(new IllegalStateException("SMTP down"))
                    .when(emailService).sendAccountAlreadyExistsEmail(any());

            register(NAME, email, PASSWORD).andExpect(status().isAccepted());
        }
    }

    @Nested
    @DisplayName("POST /api/users under concurrency")
    class Concurrency {

        @Test
        @DisplayName("Should create exactly one user and answer 202 to every simultaneous request for the same email")
        void concurrentRegistrationsOfSameEmailCreateOneUser() throws Exception {
            String email = uniqueEmail();
            int attempts = 5;
            ExecutorService pool = Executors.newFixedThreadPool(attempts);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();

            try {
                for (int i = 0; i < attempts; i++) {
                    futures.add(pool.submit(() -> {
                        start.await();
                        return register(NAME, email, PASSWORD).andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();

                for (Future<Integer> future : futures) {
                    assertThat(future.get(30, TimeUnit.SECONDS)).isEqualTo(202);
                }
            } finally {
                pool.shutdownNow();
            }

            assertThat(userRepository.findByEmail(email)).isPresent();
            verify(emailService, times(1)).sendWelcomeEmail(eq(email), any());
            verify(emailService, times(attempts - 1)).sendAccountAlreadyExistsEmail(email);
        }
    }

    @Nested
    @DisplayName("POST /api/users validation")
    class Validation {

        @ParameterizedTest(name = "{0}")
        @MethodSource("dev.Tributino.FinSight.controller.UserControllerIT#invalidRegistrations")
        @DisplayName("Should return 400, create no user and send no email for an invalid payload")
        void returns400ForInvalidPayload(String scenario, String name, String email, String password)
                throws Exception {
            register(name, email, password).andExpect(status().isBadRequest());

            assertThat(userRepository.findByEmail("valido@finsight.dev")).isEmpty();
            verifyNoInteractions(emailService);
        }

        @Test
        @DisplayName("Should return 400 and send no email for an empty body")
        void returns400ForEmptyBody() throws Exception {
            mockMvc.perform(post(USERS_ENDPOINT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(""))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(emailService);
        }
    }

    private ResultActions register(String name, String email, String password) throws Exception {
        return mockMvc.perform(post(USERS_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "%s", "email": "%s", "password": "%s"}
                        """.formatted(name, email, password)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post(LOGIN_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@finsight.dev";
    }
}