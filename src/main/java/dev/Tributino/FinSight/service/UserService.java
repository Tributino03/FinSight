package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.repository.PasswordResetTokenRepository;
import java.time.Clock;
import java.time.Instant;
import dev.Tributino.FinSight.exception.IncorrectCurrentPasswordException;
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
    private final AuthRateLimitService authRateLimitService;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final Clock clock;

    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            UserMapper userMapper,
            EmailService emailService,
            AuthRateLimitService authRateLimitService,
            PasswordResetTokenRepository passwordResetTokenRepository,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
        this.emailService = emailService;
        this.authRateLimitService = authRateLimitService;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.clock = clock;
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
        if (request.changesPassword()) {
            changePassword(loggedUser, request);
            passwordResetTokenRepository.invalidateActiveByUser(loggedUser.getId(), Instant.now(clock));
        }
        if (request.changesName()) {
            loggedUser.updateName(request.name());
        }
        User savedUser = userRepository.save(loggedUser);
        return userMapper.toResponse(savedUser);
    }

    @Transactional
    public void delete(User loggedUser) {
        userRepository.findById(loggedUser.getId()).ifPresent(persisted -> {
            persisted.ensureCanBeDeleted();
            userRepository.delete(persisted);
        });
    }

    private boolean saveIfAbsent(String name, String email, String encodedPassword) {
        try {
            userRepository.saveAndFlush(new User(name, email, encodedPassword));
            return true;
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    private void changePassword(User user, UpdateUserRequest request) {
        authRateLimitService.checkPasswordChange(user.getId()); // consome antes do BCrypt
        try {
            user.changePassword(request.currentPassword(), request.password(), passwordEncoder);
        } catch (IncorrectCurrentPasswordException ex) {
            if (authRateLimitService.claimPasswordChangeAlert(user.getId())) {
                notifyPasswordChangeAlert(user);
            }
            throw ex;
        }
        authRateLimitService.recordPasswordChangeSuccess(user.getId());
    }

    private void notifyPasswordChangeAlert(User user) {
        try {
            emailService.sendPasswordChangeAlertEmail(user.getEmail(), user.getName());
        } catch (RuntimeException ex) {
            log.error("Failed to dispatch password-change alert email", ex);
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