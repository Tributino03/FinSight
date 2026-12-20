package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class PasswordPolicyIT {

    private static final String BYTES_73 = "a".repeat(73);
    private static final String CHARS_40_BYTES_80 = "é".repeat(40);
    private static final String BYTES_72_MULTIBYTE = "é".repeat(36);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("Register rejects 73 ASCII bytes with 400 and creates no user")
    void registerRejectsTooLongAscii() throws Exception {
        register("long@finsight.dev", BYTES_73).andExpect(status().isBadRequest());
        assertThat(userRepository.findByEmail("long@finsight.dev")).isEmpty();
    }

    @Test
    @DisplayName("Register rejects 40 multibyte chars (80 bytes): @Size alone would let it through")
    void registerRejectsMultibyteOverLimit() throws Exception {
        register("multi@finsight.dev", CHARS_40_BYTES_80).andExpect(status().isBadRequest());
        assertThat(userRepository.findByEmail("multi@finsight.dev")).isEmpty();
    }

    @Test
    @DisplayName("Register accepts a password of exactly 72 bytes")
    void registerAcceptsExactly72Bytes() throws Exception {
        register("ok@finsight.dev", BYTES_72_MULTIBYTE).andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("Login rejects an oversized password with 400, before running BCrypt")
    void loginRejectsOversizedPassword() throws Exception {
        login("anyone@finsight.dev", "a".repeat(10_000)).andExpect(status().isBadRequest());
        login("anyone@finsight.dev", CHARS_40_BYTES_80).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Login does not enforce a minimum length: a short wrong password is a plain 401")
    void loginDoesNotEnforceMinimum() throws Exception {
        login("anyone@finsight.dev", "123").andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions register(String email, String password)
            throws Exception {
        return mockMvc.perform(post("/api/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Fulano", "email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password)
            throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }
}