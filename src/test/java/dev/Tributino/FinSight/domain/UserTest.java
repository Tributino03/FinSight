package dev.Tributino.FinSight.domain;

import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.exception.IncorrectCurrentPasswordException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class UserTest {

    @Nested
    @DisplayName("Constructor Validation Tests")
    class ConstructorValidationTests {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        @DisplayName("Should throw exception when user name is invalid")
        void shouldThrowExceptionWhenNameIsInvalid(String invalidName) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> new User(invalidName, "gustavo@email.com", "secret123")
            );
            assertEquals("User name cannot be empty.", ex.getMessage());
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        @DisplayName("Should throw exception when email is invalid")
        void shouldThrowExceptionWhenEmailIsInvalid(String invalidEmail) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> new User("Gustavo", invalidEmail, "secret123")
            );
            assertEquals("User email is required.", ex.getMessage());
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        @DisplayName("Should throw exception when password is invalid")
        void shouldThrowExceptionWhenPasswordIsInvalid(String invalidPassword) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> new User("Gustavo", "gustavo@email.com", invalidPassword)
            );
            assertEquals("User password is required.", ex.getMessage());
        }

        @Test
        @DisplayName("Should create user successfully when all fields are valid")
        void shouldCreateUserSuccessfully() {
            User user = new User("Gustavo", "gustavo@email.com", "secret123");

            assertEquals("Gustavo", user.getName());
            assertEquals("gustavo@email.com", user.getEmail());
            assertEquals("secret123", user.getPassword());
            assertEquals("gustavo@email.com", user.getUsername());
        }
    }

    @Nested
    @DisplayName("Domain Methods Tests")
    class DomainMethodsTests {

        @Test
        @DisplayName("Should update name successfully")
        void shouldUpdateNameSuccessfully() {
            User user = new User("Gustavo", "gustavo@email.com", "secret123");

            user.updateName("Gustavo Tributino");

            assertEquals("Gustavo Tributino", user.getName());
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        @DisplayName("Should throw exception when updating name to invalid value")
        void shouldThrowExceptionWhenUpdatingNameToInvalidValue(String invalidName) {
            User user = new User("Gustavo", "gustavo@email.com", "secret123");

            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> user.updateName(invalidName)
            );
            assertEquals("User name cannot be empty.", ex.getMessage());
        }

        @Test
        @DisplayName("Should change password successfully")
        void shouldChangePasswordSuccessfully() {
            User user = new User("Gustavo", "gustavo@email.com", "secret123");

            user.changePassword("newSecret456");

            assertEquals("newSecret456", user.getPassword());
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        @DisplayName("Should throw exception when changing password to invalid value")
        void shouldThrowExceptionWhenChangingPasswordToInvalidValue(String invalidPassword) {
            User user = new User("Gustavo", "gustavo@email.com", "secret123");

            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> user.changePassword(invalidPassword)
            );
            assertEquals("User password is required.", ex.getMessage());
        }
    }

    @Test
    @DisplayName("Disabling an enabled user revokes all issued tokens, and disabling twice bumps only once")
    void disableRevokesTokensOnce() {
        User user = new User("Gustavo", "gustavo@email.com", "secret123");

        user.disable();
        user.disable();

        assertFalse(user.isEnabled());
        assertEquals(1, user.getTokenVersion());
    }

    @Test
    @DisplayName("changePassword revokes all tokens (invariant lives in the entity)")
    void changePasswordRevokesTokens() {
        User user = new User("Gustavo", "gustavo@email.com", "secret123");

        user.changePassword("newSecret456");

        assertEquals(1, user.getTokenVersion());
    }

    @Test
    @DisplayName("changing the password with the correct current password re-encodes it and revokes tokens")
    void changePasswordWithCurrent() {
        var encoder = new BCryptPasswordEncoder(4);
        User user = new User("Gustavo", "gustavo@email.com", encoder.encode("OldPass@123"));

        user.changePassword("OldPass@123", "NewPass@456", encoder);

        assertTrue(encoder.matches("NewPass@456", user.getPassword()));
        assertEquals(1, user.getTokenVersion());
    }

    @Test
    @DisplayName("a wrong or missing current password changes nothing")
    void wrongCurrentPasswordChangesNothing() {
        var encoder = new BCryptPasswordEncoder(4);
        String hash = encoder.encode("OldPass@123");
        User user = new User("Gustavo", "gustavo@email.com", hash);

        assertThrows(IncorrectCurrentPasswordException.class,
                () -> user.changePassword("wrong", "NewPass@456", encoder));
        assertThrows(IncorrectCurrentPasswordException.class,
                () -> user.changePassword(null, "NewPass@456", encoder));

        assertEquals(hash, user.getPassword());
        assertEquals(0, user.getTokenVersion());
    }

    @Test
    @DisplayName("an administrator cannot be deleted by themselves; a regular user can")
    void ensureCanBeDeleted() {
        User admin = new User("Admin", "admin@email.com", "secret123");
        admin.changeRole(Role.ADMIN);
        User regular = new User("User", "user@email.com", "secret123");

        assertThrows(IllegalStateException.class, admin::ensureCanBeDeleted);
        assertDoesNotThrow(regular::ensureCanBeDeleted);
    }
}