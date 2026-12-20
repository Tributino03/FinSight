package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class UserSelfDeletionIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private TokenService tokenService;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("An admin cannot delete their own account, regardless of how many admins exist")
    void adminCannotSelfDelete() throws Exception {
        User a = saveUser("a", Role.ADMIN);
        saveUser("b", Role.ADMIN);
        saveUser("c", Role.ADMIN);

        mockMvc.perform(delete("/api/users/me").header("Authorization", bearer(a)))
                .andExpect(status().isConflict());

        assertThat(userRepository.findById(a.getId())).isPresent();
    }

    @Test
    @DisplayName("A demoted admin can delete their own account")
    void demotedAdminCanSelfDelete() throws Exception {
        User a = saveUser("a", Role.ADMIN);
        saveUser("b", Role.ADMIN);
        saveUser("c", Role.ADMIN);

        a.changeRole(Role.USER);
        userRepository.saveAndFlush(a);

        mockMvc.perform(delete("/api/users/me").header("Authorization", bearer(a)))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(a.getId())).isEmpty();
    }

    @Test
    @DisplayName("A regular user can delete themselves")
    void regularUserCanSelfDelete() throws Exception {
        User u = saveUser("u", Role.USER);

        mockMvc.perform(delete("/api/users/me").header("Authorization", bearer(u)))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(u.getId())).isEmpty();
    }

    private User saveUser(String name, Role role) {
        User user = new User(name, name + "@finsight.dev", "password123");
        user.changeRole(role);
        return userRepository.saveAndFlush(user);
    }

    private String bearer(User user) {
        return "Bearer " + tokenService.generateToken(user);
    }
}