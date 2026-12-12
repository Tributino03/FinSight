package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.mapper.UserMapper;
import dev.Tributino.FinSight.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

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

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private UserMapper userMapper;

    @Mock
    private EmailService emailService;

    @InjectMocks
    private UserService userService;

    private User user;

    @BeforeEach
    void setUp() {
        user = mock(User.class);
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
        void stubSave() {
            lenient().when(userRepository.save(user)).thenReturn(user);
            lenient().when(user.getPassword()).thenReturn("storedHash");
        }

        @Test
        @DisplayName("should update name and password and revoke all tokens when the current password matches")
        void shouldUpdateNameAndPasswordWhenProvided() {
            UpdateUserRequest request = new UpdateUserRequest("Updated Name", "newPassword", "current");
            UserResponse response = mock(UserResponse.class);

            when(passwordEncoder.matches("current", "storedHash")).thenReturn(true);
            when(passwordEncoder.encode("newPassword")).thenReturn("hashedNewPassword");
            when(userMapper.toResponse(user)).thenReturn(response);

            UserResponse result = userService.update(user, request);

            assertThat(result).isSameAs(response);
            verify(user).updateName("Updated Name");
            verify(user).changePassword("hashedNewPassword");
            verify(user).revokeAllTokens();
            verify(userRepository).save(user);
        }

        @Test
        @DisplayName("should revoke all tokens when only the password changes")
        void passwordChangeRevokesTokens() {
            when(passwordEncoder.matches("current", "storedHash")).thenReturn(true);
            when(passwordEncoder.encode("newPassword")).thenReturn("hashed");

            userService.update(user, new UpdateUserRequest(null, "newPassword", "current"));

            verify(user).changePassword("hashed");
            verify(user).revokeAllTokens();
            verify(user, never()).updateName(any());
        }

        @Test
        @DisplayName("should refuse a wrong current password and change nothing")
        void wrongCurrentPassword() {
            when(passwordEncoder.matches("wrong", "storedHash")).thenReturn(false);

            assertThatThrownBy(() ->
                    userService.update(user, new UpdateUserRequest("Updated Name", "newPassword", "wrong")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Current password is incorrect.");

            verify(user, never()).updateName(any());
            verify(user, never()).changePassword(any());
            verify(user, never()).revokeAllTokens();
            verify(userRepository, never()).save(any());
        }

        @Test
        @DisplayName("should refuse a missing current password without even calling the encoder")
        void missingCurrentPassword() {
            assertThatThrownBy(() ->
                    userService.update(user, new UpdateUserRequest(null, "newPassword", null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Current password is incorrect.");

            verify(passwordEncoder, never()).matches(any(), any());
            verify(user, never()).changePassword(any());
            verify(user, never()).revokeAllTokens();
        }

        @Test
        @DisplayName("should NOT require the current password, revoke tokens or touch the encoder when only the name changes")
        void nameOnlyKeepsSessions() {
            userService.update(user, new UpdateUserRequest("Updated Name", null, null));

            verify(user).updateName("Updated Name");
            verify(user, never()).changePassword(any());
            verify(user, never()).revokeAllTokens();
            verifyNoInteractions(passwordEncoder);
        }

        @Test
        @DisplayName("should ignore a blank password without requiring the current one or revoking tokens")
        void blankPasswordIsIgnored() {
            userService.update(user, new UpdateUserRequest(null, "   ", null));

            verify(user, never()).changePassword(any());
            verify(user, never()).revokeAllTokens();
            verifyNoInteractions(passwordEncoder);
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
        @DisplayName("should delete a regular user")
        void regularUser() {
            when(persisted.getRole()).thenReturn(Role.USER);

            userService.delete(user);

            verify(userRepository).delete(persisted);
        }

        @Test
        @DisplayName("should refuse to delete an admin, using the persisted role and not the stale principal")
        void adminIsRefused() {
            when(persisted.getRole()).thenReturn(Role.ADMIN);

            assertThatThrownBy(() -> userService.delete(user))
                    .isInstanceOf(IllegalStateException.class);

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