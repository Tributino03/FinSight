package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class ClientErrorContractIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private TokenService tokenService;

    private String auth;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        User user = userRepository.save(new User("Client", "client@finsight.dev", "password123"));
        auth = "Bearer " + tokenService.generateToken(user);
    }

    @Test
    @DisplayName("Missing required query parameter returns 400 with the JSON contract, not 500")
    void missingQueryParameter() throws Exception {
        mockMvc.perform(get("/api/transactions/account/1/filter")
                        .param("endDate", "2026-12-31T00:00:00")
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: startDate"));
    }

    @Test
    @DisplayName("Unsupported Content-Type returns 415 with the JSON contract, not 500")
    void unsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .header("Authorization", auth)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("name=abc"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    @DisplayName("Control: wrong HTTP method still returns 405")
    void methodNotAllowed() throws Exception {
        mockMvc.perform(post("/api/users/me").header("Authorization", auth))
                .andExpect(status().isMethodNotAllowed());
    }
}