package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.UserStatusUpdateRequest;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.event.PasswordResetRequestedEvent;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@RecordApplicationEvents
class UserConcurrencyIT {

    private static final String EMAIL = "stale@finsight.dev";
    private static final String OLD_PASSWORD = "Senha@12345";
    private static final String RESET_PASSWORD = "Resetada@678";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AdminService adminService;
    @Autowired private PasswordResetService passwordResetService;
    @Autowired private ApplicationEvents events;

    @MockitoBean private EmailService emailService;

    private Long userId;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        userId = userRepository.save(
                new User("Original", EMAIL, passwordEncoder.encode(OLD_PASSWORD))).getId();
    }

    @Test
    @DisplayName("Admin disables the user during PATCH /me: 409 and the user stays disabled")
    void disableDuringPatchIsNotReverted() throws Exception {
        User admin = new User("Admin", "admin-stale@finsight.dev", passwordEncoder.encode(OLD_PASSWORD));
        admin.changeRole(Role.ADMIN);
        admin = userRepository.save(admin);
        User stale = userRepository.findById(userId).orElseThrow();

        adminService.updateStatus(admin, userId, new UserStatusUpdateRequest(false));

        patchMe(stale, """
                {"name": "Novo Nome"}
                """).andExpect(status().isConflict());

        User persisted = userRepository.findById(userId).orElseThrow();
        assertThat(persisted.isEnabled()).isFalse();
        assertThat(persisted.getTokenVersion()).isEqualTo(1);
        assertThat(persisted.getName()).isEqualTo("Original");
    }

    @Test
    @DisplayName("Password reset during PATCH /me: 409 and the reset password survives")
    void passwordResetDuringPatchIsNotReverted() throws Exception {
        User stale = userRepository.findById(userId).orElseThrow();

        passwordResetService.requestPasswordReset(EMAIL);
        String rawToken = events.stream(PasswordResetRequestedEvent.class)
                .findFirst()
                .orElseThrow()
                .rawToken();
        passwordResetService.resetPassword(rawToken, RESET_PASSWORD);

        patchMe(stale, """
                {"password": "Atacante@999", "currentPassword": "%s"}
                """.formatted(OLD_PASSWORD)).andExpect(status().isConflict());

        User persisted = userRepository.findById(userId).orElseThrow();
        assertThat(passwordEncoder.matches(RESET_PASSWORD, persisted.getPassword())).isTrue();
        assertThat(persisted.getTokenVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("Role change during PATCH /me: 409 and the new role survives")
    void roleChangeDuringPatchIsNotReverted() throws Exception {
        User stale = userRepository.findById(userId).orElseThrow();
        User current = userRepository.findById(userId).orElseThrow();
        current.changeRole(Role.ADMIN);
        userRepository.saveAndFlush(current);

        patchMe(stale, """
                {"name": "Novo Nome"}
                """).andExpect(status().isConflict());

        assertThat(userRepository.findById(userId).orElseThrow().getRole()).isEqualTo(Role.ADMIN);
    }

    private ResultActions patchMe(User principal, String body) throws Exception {
        return mockMvc.perform(patch("/api/users/me")
                .with(user(principal))
                .contentType(APPLICATION_JSON)
                .content(body));
    }
}