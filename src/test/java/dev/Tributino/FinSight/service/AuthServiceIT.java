package dev.Tributino.FinSight.service;

import com.auth0.jwt.interfaces.DecodedJWT;
import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@Transactional
class AuthServiceIT {

    private static final String EMAIL = "test@gmail.com";
    private static final String PASSWORD = "123456";

    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private TokenService tokenService;
    @Autowired private TokenBlacklistService blacklistService;
    @Autowired private PasswordEncoder passwordEncoder;

    private User user;

    @BeforeEach
    void setUp() {
        user = userRepository.saveAndFlush(new User("Gustavo", EMAIL, passwordEncoder.encode(PASSWORD)));
    }

    private DecodedJWT decode(String token) {
        DecodedJWT jwt = tokenService.decodeToken(token);
        assertThat(jwt).as("token must be valid and decodable").isNotNull();
        return jwt;
    }

    @Nested
    @DisplayName("login")
    class Login {

        @Test
        @DisplayName("issues a token with subject, jti and the user's current tokenVersion")
        void issuesTokenWithExpectedClaims() {
            String token = authService.login(EMAIL, PASSWORD);

            DecodedJWT jwt = decode(token);
            assertThat(jwt.getSubject()).isEqualTo(String.valueOf(user.getId()));
            assertThat(jwt.getId()).isNotBlank();
            assertThat(jwt.getClaim("tokenVersion").asInt()).isEqualTo(user.getTokenVersion());
        }

        @Test
        @DisplayName("issues a different jti on every login")
        void jtiIsUniquePerLogin() {
            String first = decode(authService.login(EMAIL, PASSWORD)).getId();
            String second = decode(authService.login(EMAIL, PASSWORD)).getId();

            assertThat(first).isNotEqualTo(second);
        }

        @Test
        @DisplayName("normalizes the email (trim + lowercase)")
        void normalizesEmail() {
            assertThat(authService.login("  TEST@Gmail.COM ", PASSWORD)).isNotBlank();
        }

        @Test
        @DisplayName("after revokeAllTokens() a new login carries the bumped tokenVersion")
        void loginAfterRevocationCarriesNewVersion() {
            user.revokeAllTokens();
            userRepository.saveAndFlush(user);

            String token = authService.login(EMAIL, PASSWORD);

            assertThat(decode(token).getClaim("tokenVersion").asInt()).isEqualTo(1);
        }

        @Test
        @DisplayName("rejects a wrong password with BadCredentialsException")
        void wrongPassword() {
            assertThatThrownBy(() -> authService.login(EMAIL, "wrong-password"))
                    .isInstanceOf(BadCredentialsException.class);
        }

        @Test
        @DisplayName("rejects an unknown email with BadCredentialsException")
        void unknownEmail() {
            assertThatThrownBy(() -> authService.login("wrong-email@gmail.com", PASSWORD))
                    .isInstanceOf(BadCredentialsException.class);
        }

        @Test
        @DisplayName("unknown email and wrong password are indistinguishable (same type and message)")
        void unknownEmailAndWrongPasswordAreIndistinguishable() {
            Throwable wrongPassword = catchThrowable(() -> authService.login(EMAIL, "wrong-password"));
            Throwable unknownEmail = catchThrowable(() -> authService.login("wrong-email@gmail.com", PASSWORD));

            assertThat(unknownEmail)
                    .isInstanceOf(wrongPassword.getClass())
                    .hasMessage(wrongPassword.getMessage());
        }

        @Test
        @DisplayName("rejects a disabled user even with the correct password and issues no token")
        void disabledUser() {
            user.disable();
            userRepository.saveAndFlush(user);

            assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD))
                    .isInstanceOf(AuthenticationException.class)
                    .isInstanceOf(DisabledException.class);
        }
    }

    @Nested
    @DisplayName("logout")
    class Logout {

        @Test
        @DisplayName("revokes the token's jti")
        void revokesToken() {
            String token = authService.login(EMAIL, PASSWORD);
            String jti = decode(token).getId();
            assertThat(blacklistService.isRevoked(jti)).isFalse();

            authService.logout(token);

            assertThat(blacklistService.isRevoked(jti)).isTrue();
        }

        @Test
        @DisplayName("revokes only the current session, not the user's other tokens")
        void revokesOnlyCurrentSession() {
            String current = authService.login(EMAIL, PASSWORD);
            String other = authService.login(EMAIL, PASSWORD);

            authService.logout(current);

            assertThat(blacklistService.isRevoked(decode(current).getId())).isTrue();
            assertThat(blacklistService.isRevoked(decode(other).getId())).isFalse();
        }

        @Test
        @DisplayName("is idempotent")
        void idempotent() {
            String token = authService.login(EMAIL, PASSWORD);

            authService.logout(token);

            assertThatCode(() -> authService.logout(token)).doesNotThrowAnyException();
            assertThat(blacklistService.isRevoked(decode(token).getId())).isTrue();
        }

        @ParameterizedTest(name = "ignores invalid token \"{0}\"")
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "garbage", "a.b.c"})
        @DisplayName("ignores null, blank and malformed tokens without throwing")
        void ignoresInvalidTokens(String invalid) {
            assertThatCode(() -> authService.logout(invalid)).doesNotThrowAnyException();
        }
    }
}