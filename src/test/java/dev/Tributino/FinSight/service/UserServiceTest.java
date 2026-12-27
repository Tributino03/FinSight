package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.exception.IncorrectCurrentPasswordException;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.mapper.UserMapper;
import dev.Tributino.FinSight.repository.PasswordResetTokenRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserService Unit Tests")
class UserServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-10T10:00:00Z");

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private UserMapper userMapper;

    @Mock
    private EmailService emailService;

    @Mock
    private AuthRateLimitService authRateLimitService;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    private UserService userService;

    private User user;

    @BeforeEach
    void setUp() {
        user = mock(User.class);
        userService = new UserService(
                userRepository,
                passwordEncoder,
                userMapper,
                emailService,
                authRateLimitService,
                passwordResetTokenRepository,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        @DisplayName("should return UserResponse when user exists")
        void shouldReturnUserResponseWhenUserExists() {
            UserResponse response = mock(UserResponse.class);

            when(userRepository.findById(1L)).thenReturn(Optional.of(user));
            when(userMapper.toResponse(user)).thenReturn(response);

            UserResponse result = userService.findById(1L);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(userRepository).findById(1L);
            verify(userMapper).toResponse(user);
        }

        @Test
        @DisplayName("should throw EntityNotFoundException when user does not exist")
        void shouldThrowEntityNotFoundExceptionWhenUserNotFound() {
            when(userRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> userService.findById(99L))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("User not found");

            verify(userMapper, never()).toResponse(any());
        }
    }

    @Nested
    @DisplayName("register")
    class Register {

        private final RegisterRequest request =
                new RegisterRequest("Fulano", "  Novo@FinSight.dev ", "Senha@2026");

        @BeforeEach
        void stubEncoder() {
            when(passwordEncoder.encode("Senha@2026")).thenReturn("hash");
        }

        @Test
        @DisplayName("should save the user with a normalized email and an encoded password when the email is available")
        void savesUserWithNormalizedEmailAndEncodedPassword() {
            when(userRepository.existsByEmail("novo@finsight.dev")).thenReturn(false);

            userService.register(request);

            ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
            verify(userRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getEmail()).isEqualTo("novo@finsight.dev");
            assertThat(saved.getValue().getPassword()).isEqualTo("hash");
        }

        @Test
        @DisplayName("should send only the welcome email when the email is available")
        void sendsOnlyWelcomeWhenAvailable() {
            when(userRepository.existsByEmail("novo@finsight.dev")).thenReturn(false);

            userService.register(request);

            verify(emailService).sendWelcomeEmail("novo@finsight.dev", "Fulano");
            verify(emailService, never()).sendAccountAlreadyExistsEmail(any());
        }

        @Test
        @DisplayName("should not save and should notify the owner when the email is already registered")
        void notifiesOwnerWhenAlreadyRegistered() {
            when(userRepository.existsByEmail("novo@finsight.dev")).thenReturn(true);

            userService.register(request);

            verify(userRepository, never()).saveAndFlush(any());
            verify(emailService).sendAccountAlreadyExistsEmail("novo@finsight.dev");
            verify(emailService, never()).sendWelcomeEmail(any(), any());
        }

        @Test
        @DisplayName("should encode the password even when the email is already registered (no timing leak)")
        void encodesPasswordEvenWhenAlreadyRegistered() {
            when(userRepository.existsByEmail(anyString())).thenReturn(true);

            userService.register(request);

            verify(passwordEncoder).encode("Senha@2026");
        }

        @Test
        @DisplayName("should treat a concurrent duplicate insert as already registered")
        void treatsConcurrentDuplicateAsAlreadyRegistered() {
            when(userRepository.existsByEmail(anyString())).thenReturn(false);
            when(userRepository.saveAndFlush(any(User.class)))
                    .thenThrow(new DataIntegrityViolationException("duplicate key"));

            assertDoesNotThrow(() -> userService.register(request));

            verify(emailService).sendAccountAlreadyExistsEmail("novo@finsight.dev");
            verify(emailService, never()).sendWelcomeEmail(any(), any());
        }

        @Test
        @DisplayName("should not fail when the welcome email cannot be sent")
        void swallowsWelcomeEmailFailure() {
            when(userRepository.existsByEmail(anyString())).thenReturn(false);
            doThrow(new IllegalStateException("SMTP down")).when(emailService).sendWelcomeEmail(any(), any());

            assertDoesNotThrow(() -> userService.register(request));
        }

        @Test
        @DisplayName("should not fail when the account-exists email cannot be sent")
        void swallowsAccountExistsEmailFailure() {
            when(userRepository.existsByEmail(anyString())).thenReturn(true);
            doThrow(new IllegalStateException("SMTP down")).when(emailService).sendAccountAlreadyExistsEmail(any());

            assertDoesNotThrow(() -> userService.register(request));
        }
    }

    @Nested
    @DisplayName("update")
    class Update {

        @BeforeEach
        void stub() {
            lenient().when(userRepository.save(user)).thenReturn(user);
            lenient().when(user.getId()).thenReturn(1L);
            lenient().when(user.getEmail()).thenReturn("u@finsight.dev");
            lenient().when(user.getName()).thenReturn("User");
        }

        @Test
        @DisplayName("should check the limit, change password, reset the counter, invalidate reset links, then save")
        void passwordAndName() {
            UserResponse response = mock(UserResponse.class);
            when(userMapper.toResponse(user)).thenReturn(response);

            UserResponse result = userService.update(user, new UpdateUserRequest("Updated Name", "newPassword", "current"));

            assertThat(result).isSameAs(response);
            InOrder order = inOrder(authRateLimitService, user, passwordResetTokenRepository, userRepository);
            order.verify(authRateLimitService).checkPasswordChange(1L);
            order.verify(user).changePassword("current", "newPassword", passwordEncoder);
            order.verify(authRateLimitService).recordPasswordChangeSuccess(1L);
            order.verify(passwordResetTokenRepository).invalidateActiveByUser(1L, NOW);
            order.verify(user).updateName("Updated Name");
            order.verify(userRepository).save(user);
        }

        @Test
        @DisplayName("should change nothing and rethrow when the current password is wrong")
        void wrongCurrentPassword() {
            doThrow(new IncorrectCurrentPasswordException())
                    .when(user).changePassword("wrong", "newPassword", passwordEncoder);

            assertThatThrownBy(() -> userService.update(user, new UpdateUserRequest("Updated Name", "newPassword", "wrong")))
                    .isInstanceOf(IncorrectCurrentPasswordException.class);

            verify(authRateLimitService).claimPasswordChangeAlert(1L);
            verify(authRateLimitService, never()).recordPasswordChangeSuccess(any());
            verify(user, never()).updateName(any());
            verify(userRepository, never()).save(any());
            verifyNoInteractions(emailService, passwordResetTokenRepository);
        }

        @Test
        @DisplayName("should send the alert email only when the alert is claimed")
        void lockoutSendsAlert() {
            doThrow(new IncorrectCurrentPasswordException())
                    .when(user).changePassword(any(), any(), any());
            when(authRateLimitService.claimPasswordChangeAlert(1L)).thenReturn(true);

            assertThatThrownBy(() -> userService.update(user, new UpdateUserRequest(null, "newPassword", "wrong")))
                    .isInstanceOf(IncorrectCurrentPasswordException.class);

            verify(emailService).sendPasswordChangeAlertEmail("u@finsight.dev", "User");
        }

        @Test
        @DisplayName("an alert email failure must not mask the original error")
        void alertFailureDoesNotMaskError() {
            doThrow(new IncorrectCurrentPasswordException()).when(user).changePassword(any(), any(), any());
            when(authRateLimitService.claimPasswordChangeAlert(1L)).thenReturn(true);
            doThrow(new IllegalStateException("SMTP down")).when(emailService).sendPasswordChangeAlertEmail(any(), any());

            assertThatThrownBy(() -> userService.update(user, new UpdateUserRequest(null, "newPassword", "wrong")))
                    .isInstanceOf(IncorrectCurrentPasswordException.class);
        }

        @Test
        @DisplayName("should not touch the entity when the user is rate limited")
        void rateLimited() {
            doThrow(new TooManyRequestsException(60)).when(authRateLimitService).checkPasswordChange(1L);

            assertThatThrownBy(() -> userService.update(user, new UpdateUserRequest(null, "newPassword", "current")))
                    .isInstanceOf(TooManyRequestsException.class);

            verify(user, never()).changePassword(any(), any(), any());
            verify(authRateLimitService, never()).claimPasswordChangeAlert(any());
        }

        @Test
        @DisplayName("name-only change never touches the limiter, the encoder or the password")
        void nameOnly() {
            userService.update(user, new UpdateUserRequest("Updated Name", null, null));

            verify(user).updateName("Updated Name");
            verify(user, never()).changePassword(any(), any(), any());
            verifyNoInteractions(authRateLimitService, passwordEncoder);
            verifyNoInteractions(passwordResetTokenRepository);
        }

        @Test
        @DisplayName("a blank password is treated as 'not changing the password'")
        void blankPasswordIgnored() {
            userService.update(user, new UpdateUserRequest(null, "   ", null));

            verify(user, never()).changePassword(any(), any(), any());
            verifyNoInteractions(authRateLimitService);
        }
    }

    @Nested
    @DisplayName("delete")
    class Delete {

        private User persisted;

        @BeforeEach
        void setUpPersisted() {
            persisted = mock(User.class);
            lenient().when(user.getId()).thenReturn(1L);
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(persisted));
        }

        @Test
        @DisplayName("should ask the persisted entity whether it can be deleted, then delete it")
        void deletes() {
            userService.delete(user);

            InOrder order = inOrder(persisted, userRepository);
            order.verify(persisted).ensureCanBeDeleted();
            order.verify(userRepository).delete(persisted);
        }

        @Test
        @DisplayName("should not delete when the entity refuses (admin)")
        void refused() {
            doThrow(new IllegalStateException("Administrators cannot delete their own account."))
                    .when(persisted).ensureCanBeDeleted();

            assertThatThrownBy(() -> userService.delete(user)).isInstanceOf(IllegalStateException.class);

            verify(userRepository, never()).delete(any());
        }

        @Test
        @DisplayName("should do nothing when the user was already deleted")
        void alreadyDeleted() {
            when(userRepository.findById(1L)).thenReturn(Optional.empty());

            userService.delete(user);

            verify(userRepository, never()).delete(any());
        }
    }
}