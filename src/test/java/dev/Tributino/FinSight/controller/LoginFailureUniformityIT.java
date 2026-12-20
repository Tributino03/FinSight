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
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class LoginFailureUniformityIT {

    private static final String PASSWORD = "Senha@12345";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();

        userRepository.save(new User("Active", "active@finsight.dev", passwordEncoder.encode(PASSWORD)));

        User disabled = new User("Disabled", "disabled@finsight.dev", passwordEncoder.encode(PASSWORD));
        disabled.disable();
        userRepository.save(disabled);
    }

    @Test
    @DisplayName("Disabled user with the CORRECT password gets 401, never 500")
    void disabledUserWithCorrectPasswordReturns401() throws Exception {
        mockMvc.perform(request("disabled@finsight.dev", PASSWORD))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Wrong password, unknown email and disabled user are indistinguishable (status and body)")
    void allFailuresLookTheSame() throws Exception {
        MvcResult wrongPassword = login("active@finsight.dev", "SenhaErrada@1");
        MvcResult unknownEmail = login("ghost@finsight.dev", PASSWORD);
        MvcResult disabledUser = login("disabled@finsight.dev", PASSWORD);

        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getResponse().getStatus()).isEqualTo(401);
        assertThat(disabledUser.getResponse().getStatus()).isEqualTo(401);

        String expected = normalize(wrongPassword.getResponse().getContentAsString());
        assertThat(normalize(unknownEmail.getResponse().getContentAsString())).isEqualTo(expected);
        assertThat(normalize(disabledUser.getResponse().getContentAsString())).isEqualTo(expected);
    }

    @Test
    @DisplayName("The failure body never reveals that the account is disabled and carries no token")
    void bodyDoesNotRevealStatus() throws Exception {
        String body = login("disabled@finsight.dev", PASSWORD).getResponse().getContentAsString();

        assertThat(body.toLowerCase())
                .doesNotContain("disabled")
                .doesNotContain("desabilitad")
                .doesNotContain("token")
                .doesNotContain("Exception");
    }

    @Test
    @DisplayName("Control: the active user still logs in")
    void activeUserStillLogsIn() throws Exception {
        mockMvc.perform(request("active@finsight.dev", PASSWORD)).andExpect(status().isOk());
    }

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(request(email, password)).andReturn();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(
            String email, String password) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password));
    }

    private static String normalize(String json) {
        return json.replaceFirst("\"timestamp\"\\s*:\\s*\"[^\"]+\"", "\"timestamp\":\"<ignored>\"");
    }
}