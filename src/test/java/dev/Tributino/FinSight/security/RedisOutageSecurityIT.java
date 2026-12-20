package dev.Tributino.FinSight.security;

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
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class RedisOutageSecurityIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private TokenService tokenService;

    @MockitoSpyBean
    private StringRedisTemplate redisTemplate;

    private String token;

    @BeforeEach
    void setUp() {
        reset(redisTemplate);
        userRepository.deleteAll();
        User user = userRepository.save(new User("Redis", "redis@finsight.dev", "password123"));
        token = tokenService.generateToken(user);
    }

    @Test
    @DisplayName("Control: with Redis healthy the token is accepted")
    void healthyRedisAcceptsToken() throws Exception {
        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Redis down while validating a token: 503 with the standard JSON body (fail-closed), never 500")
    void redisDownOnAuthenticatedRequestReturns503() throws Exception {
        doThrow(new QueryTimeoutException("redis down")).when(redisTemplate).hasKey(anyString());

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(content().string(not(containsString("redis"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    @DisplayName("Redis down on a request without token: no Redis lookup, so it still answers 401")
    void redisDownDoesNotAffectRequestsWithoutToken() throws Exception {
        doThrow(new QueryTimeoutException("redis down")).when(redisTemplate).hasKey(anyString());

        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Redis down on logout: 503 with the standard JSON body, never 500")
    void redisDownOnLogoutReturns503() throws Exception {
        doThrow(new QueryTimeoutException("redis down")).when(redisTemplate).opsForValue();

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }
}