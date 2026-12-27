package dev.Tributino.FinSight.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenBlacklistService;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import({TestcontainersConfig.class, SecurityIntegrationTest.SecurityProbeController.class})
class SecurityIntegrationTest {

    private static final String PROTECTED_URL = "/api/security-probe";
    private static final String ADMIN_URL = "/api/admin/security-probe";
    private static final String METHOD_URL = "/api/method-probe";
    private static final String ISSUER = "FinSight API";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private TokenService tokenService;
    @Autowired private TokenBlacklistService blacklistService;

    @Value("${api.security.token.secret}")
    private String secret;

    @RestController
    public static class SecurityProbeController {
        @GetMapping(PROTECTED_URL)
        String protectedEndpoint() { return "ok"; }

        @GetMapping(ADMIN_URL)
        String adminEndpoint() { return "ok"; }

        @GetMapping("/api/method-probe")
        @PreAuthorize("hasRole('ADMIN')")
        public String methodSecured() { return "ok"; }
    }

    @Nested
    @DisplayName("Authentication")
    class Authentication {

        @Test
        @DisplayName("Token issued by TokenService authenticates an active user")
        void activeUserWithValidTokenCanAccessProtectedEndpoint() throws Exception {
            User user = saveUser(Role.USER, true);

            perform(PROTECTED_URL, tokenService.generateToken(user)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("Control: a hand-built token with every claim is accepted (the helper is not the cause of the other 401s)")
        void handBuiltValidTokenIsAccepted() throws Exception {
            User user = saveUser(Role.USER, true);

            perform(PROTECTED_URL, sign(validToken(user), secret)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("Expired token returns 401")
        void expiredToken() throws Exception {
            User user = saveUser(Role.USER, true);
            String token = sign(validToken(user).withExpiresAt(Instant.now().minusSeconds(60)), secret);

            perform(PROTECTED_URL, token).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Malformed token returns 401")
        void malformedToken() throws Exception {
            perform(PROTECTED_URL, "isto.nao.e.um.jwt").andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token signed with another secret returns 401")
        void tokenSignedWithAnotherSecret() throws Exception {
            User user = saveUser(Role.USER, true);

            perform(PROTECTED_URL, sign(validToken(user), "outra-chave-qualquer-com-tamanho-suficiente"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token with a different issuer returns 401")
        void tokenWithWrongIssuer() throws Exception {
            User user = saveUser(Role.USER, true);

            perform(PROTECTED_URL, sign(validToken(user).withIssuer("Other API"), secret))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token for a user that does not exist returns 401")
        void tokenForUnknownUser() throws Exception {
            String token = sign(JWT.create()
                    .withIssuer(ISSUER)
                    .withSubject("fantasma@finsight.test")
                    .withJWTId(UUID.randomUUID().toString())
                    .withClaim("tokenVersion", 0)
                    .withExpiresAt(Instant.now().plusSeconds(3600)), secret);

            perform(PROTECTED_URL, token).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Request without Authorization header returns 401 with JSON body")
        void requestWithoutToken() throws Exception {
            mockMvc.perform(get(PROTECTED_URL))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        }

        @Test
        @DisplayName("Non-Bearer scheme returns 401")
        void nonBearerScheme() throws Exception {
            User user = saveUser(Role.USER, true);

            mockMvc.perform(get(PROTECTED_URL)
                            .header("Authorization", "Basic " + tokenService.generateToken(user)))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("tokenVersion")
    class TokenVersion {

        @Test
        @DisplayName("Token without the tokenVersion claim returns 401 (legacy tokens are rejected)")
        void tokenWithoutTokenVersionClaim() throws Exception {
            User user = saveUser(Role.USER, true);
            String token = sign(JWT.create()
                    .withIssuer(ISSUER)
                    .withSubject(user.getEmail())
                    .withJWTId(UUID.randomUUID().toString())
                    .withExpiresAt(Instant.now().plusSeconds(3600)), secret);

            perform(PROTECTED_URL, token).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token issued before revokeAllTokens() returns 401")
        void staleTokenVersion() throws Exception {
            User user = saveUser(Role.USER, true);
            String oldToken = tokenService.generateToken(user);

            user.revokeAllTokens();
            userRepository.saveAndFlush(user);

            perform(PROTECTED_URL, oldToken).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token with a version AHEAD of the user's returns 401 (comparison is equality, not >=)")
        void tokenVersionAhead() throws Exception {
            User user = saveUser(Role.USER, true);
            String token = sign(validToken(user).withClaim("tokenVersion", user.getTokenVersion() + 1), secret);

            perform(PROTECTED_URL, token).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("Token issued AFTER revokeAllTokens() is accepted")
        void freshTokenAfterRevocationIsAccepted() throws Exception {
            User user = saveUser(Role.USER, true);
            user.revokeAllTokens();
            userRepository.saveAndFlush(user);

            perform(PROTECTED_URL, tokenService.generateToken(user)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("Token revoked individually (blacklisted jti) returns 401")
        void blacklistedJti() throws Exception {
            User user = saveUser(Role.USER, true);
            String jti = UUID.randomUUID().toString();
            Instant exp = Instant.now().plusSeconds(3600);
            blacklistService.revoke(jti, exp);

            String token = sign(validToken(user).withJWTId(jti).withExpiresAt(exp), secret);

            perform(PROTECTED_URL, token).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("User status")
    class UserStatus {

        @Test
        @DisplayName("Disabled user with a still-valid JWT returns 401 with JSON body")
        void disabledUser() throws Exception {
            User user = saveUser(Role.USER, false);

            mockMvc.perform(get(PROTECTED_URL).header("Authorization", bearer(tokenService.generateToken(user))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        }

        @Test
        @DisplayName("A token issued before disable/enable stays invalid after the user is re-enabled")
        void tokenIssuedBeforeDisableStaysInvalidAfterReEnable() throws Exception {
            User user = saveUser(Role.USER, true);
            String oldToken = tokenService.generateToken(user);

            user.disable();
            user = userRepository.saveAndFlush(user);
            user.enable();
            userRepository.saveAndFlush(user);

            perform(PROTECTED_URL, oldToken).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("Authorization")
    class AuthorizationRules {

        @Test
        @DisplayName("USER role gets 403 with JSON body on /api/admin/**")
        void userRoleOnAdminEndpoint() throws Exception {
            User user = saveUser(Role.USER, true);

            mockMvc.perform(get(ADMIN_URL).header("Authorization", bearer(tokenService.generateToken(user))))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        }

        @Test
        @DisplayName("ADMIN role accesses /api/admin/**")
        void adminRoleOnAdminEndpoint() throws Exception {
            User admin = saveUser(Role.ADMIN, true);

            perform(ADMIN_URL, tokenService.generateToken(admin)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("Admin demoted to USER loses access immediately, even with the old token (role is read from the DB, not the JWT)")
        void demotedAdminLosesAccess() throws Exception {
            User admin = saveUser(Role.ADMIN, true);
            String token = tokenService.generateToken(admin);
            perform(ADMIN_URL, token).andExpect(status().isOk());

            admin.changeRole(Role.USER);
            userRepository.saveAndFlush(admin);

            perform(ADMIN_URL, token).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("Disabled ADMIN gets 401, not 200, on /api/admin/**")
        void disabledAdmin() throws Exception {
            User admin = saveUser(Role.ADMIN, false);

            perform(ADMIN_URL, tokenService.generateToken(admin)).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("@PreAuthorize is enforced (method security enabled): USER gets 403, ADMIN gets 200")
        void preAuthorizeIsEnforced() throws Exception {
            User user = saveUser(Role.USER, true);
            User admin = saveUser(Role.ADMIN, true);

            perform(METHOD_URL, tokenService.generateToken(user)).andExpect(status().isForbidden());
            perform(METHOD_URL, tokenService.generateToken(admin)).andExpect(status().isOk());
        }
    }

    private ResultActions perform(String url, String token) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", bearer(token)));
    }

    private User saveUser(Role role, boolean enabled) {
        User user = new User("Test User", "user-" + UUID.randomUUID() + "@finsight.test",
                passwordEncoder.encode("123456"));
        user.changeRole(role);
        if (!enabled) {
            user.disable();
        }
        return userRepository.saveAndFlush(user);
    }

    private JWTCreator.Builder validToken(User user) {
        return JWT.create()
                .withIssuer(ISSUER)
                .withSubject(String.valueOf(user.getId()))
                .withJWTId(UUID.randomUUID().toString())
                .withClaim("tokenVersion", user.getTokenVersion())
                .withExpiresAt(Instant.now().plusSeconds(3600));
    }

    private String sign(JWTCreator.Builder builder, String signingSecret) {
        return builder.sign(Algorithm.HMAC256(signingSecret));
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}