package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.mapper.UserMapper;
import dev.Tributino.FinSight.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;
    private final EmailService emailService;

    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            UserMapper userMapper,
            EmailService emailService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
        this.emailService = emailService;
    }

    @Transactional(readOnly = true)
    public UserResponse findById(Long id) {
        return userMapper.toResponse(this.findEntityById(id));
    }

    User findEntityById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
    }

    public void register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        String encodedPassword = passwordEncoder.encode(request.password());

        if (userRepository.existsByEmail(normalizedEmail)
                || !saveIfAbsent(request.name(), normalizedEmail, encodedPassword)) {
            notifyAccountAlreadyExists(normalizedEmail);
            return;
        }
        notifyWelcome(normalizedEmail, request.name());
    }

    @Transactional
    public UserResponse update(User loggedUser, UpdateUserRequest request) {
        boolean changingPassword = request.password() != null && !request.password().isBlank();

        if (changingPassword) {
            confirmCurrentPassword(loggedUser, request.currentPassword());
        }

        if (request.name() != null && !request.name().isBlank()) {
            loggedUser.updateName(request.name());
        }

        if (changingPassword) {
            loggedUser.changePassword(passwordEncoder.encode(request.password()));
            loggedUser.revokeAllTokens();
        }

        User savedUser = userRepository.save(loggedUser);
        return userMapper.toResponse(savedUser);
    }

    private void confirmCurrentPassword(User user, String currentPassword) {
        if (currentPassword == null
                || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }
    }

    @Transactional
    public void delete(User loggedUser) {
        User persisted = userRepository.findById(loggedUser.getId()).orElse(null);
        if (persisted == null) {
            return;
        }
        if (persisted.getRole() == Role.ADMIN) {
            throw new IllegalStateException("Administrators cannot delete their own account. "
                    + "Ask another administrator to demote you first.");
        }
        userRepository.delete(persisted);
    }

    private boolean saveIfAbsent(String name, String email, String encodedPassword) {
        try {
            userRepository.saveAndFlush(new User(name, email, encodedPassword));
            return true;
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    private void notifyWelcome(String email, String name) {
        try {
            emailService.sendWelcomeEmail(email, name);
        } catch (RuntimeException ex) {
            log.error("Failed to dispatch welcome email", ex);
        }
    }

    private void notifyAccountAlreadyExists(String email) {
        try {
            emailService.sendAccountAlreadyExistsEmail(email);
        } catch (RuntimeException ex) {
            log.error("Failed to dispatch account-already-exists email", ex);
        }
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}