package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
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

        @Test
        @DisplayName("should update both name and password when both are provided")
        void shouldUpdateNameAndPasswordWhenProvided() {
            UpdateUserRequest request = new UpdateUserRequest("Updated Name", "newPassword");
            UserResponse response = mock(UserResponse.class);

            when(passwordEncoder.encode("newPassword")).thenReturn("hashedNewPassword");
            when(userRepository.save(user)).thenReturn(user);
            when(userMapper.toResponse(user)).thenReturn(response);

            UserResponse result = userService.update(user, request);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(user).updateName("Updated Name");
            verify(user).changePassword("hashedNewPassword");
            verify(userRepository).save(user);
            verify(userMapper).toResponse(user);
        }
    }

    @Nested
    @DisplayName("delete")
    class Delete {

        @Test
        @DisplayName("should delete authenticated user")
        void shouldDeleteAuthenticatedUser() {
            userService.delete(user);

            verify(userRepository).delete(user);
        }
    }
}