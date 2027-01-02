package dev.Tributino.FinSight.security;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class SecurityExposureIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private TokenService tokenService;

    @Test
    @DisplayName("anonymous health check returns 200 without details")
    void anonymousHealthReturnsUpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @ParameterizedTest(name = "/actuator/{0} is not exposed, even to an authenticated user")
    @ValueSource(strings = {"env", "heapdump", "beans", "configprops", "mappings", "loggers", "threaddump"})
    @DisplayName("sensitive actuator endpoints are not reachable")
    void sensitiveActuatorEndpointsAreHidden(String endpoint) throws Exception {
        userRepository.deleteAll();
        User user = userRepository.save(new User("Actuator", "actuator@finsight.dev", "password123"));
        String token = tokenService.generateToken(user);

        int status = mockMvc.perform(get("/actuator/" + endpoint)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();

        assertThat(status).isIn(403, 404);
    }

    @Test
    @DisplayName("no CORS is granted to foreign origins (secure default until a frontend origin is configured)")
    void foreignOriginGetsNoCorsHeaders() throws Exception {
        var response = mockMvc.perform(options("/api/accounts")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andReturn().getResponse();

        assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();
    }
}