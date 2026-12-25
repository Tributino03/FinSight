package dev.Tributino.FinSight.domain;

import dev.Tributino.FinSight.enums.Role;
import dev.Tributino.FinSight.exception.IncorrectCurrentPasswordException;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

@Entity
@Table(name = "users")
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    @CreationTimestamp
    private LocalDateTime createdAt;

    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 0;

    @Version
    @Column(nullable = false)
    private Long version;

    protected User() {
    }

    public User(String name, String email, String password) {
        validateName(name);
        validateEmail(email);
        validatePassword(password);

        this.name = name;
        this.email = normalizeEmail(email);
        this.password = password;
        this.role = Role.USER;
        this.enabled = true;
    }

    public void updateName(String newName) {
        validateName(newName);
        this.name = newName;
    }

    public void changeRole(Role newRole) {
        if (newRole == null) {
            throw new IllegalArgumentException("Role cannot be null.");
        }
        this.role = newRole;
    }

    private void validateName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("User name cannot be empty.");
        }
    }

    private void validateEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("User email is required.");
        }
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void validatePassword(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("User password is required.");
        }
    }

    public void enable() {
        this.enabled = true;
    }

    public void disable() {
        if (this.enabled) {
            this.enabled = false;
            this.tokenVersion++;
        }
    }

    public void changePassword(String newEncodedPassword) {
        validatePassword(newEncodedPassword);
        this.password = newEncodedPassword;
        this.tokenVersion++;
    }

    public boolean matchesPassword(String rawPassword, PasswordEncoder encoder) {
        return rawPassword != null && encoder.matches(rawPassword, this.password);
    }

    public void changePassword(String currentRawPassword, String newRawPassword, PasswordEncoder encoder) {
        if (!matchesPassword(currentRawPassword, encoder)) {
            throw new IncorrectCurrentPasswordException();
        }
        changePassword(encoder.encode(newRawPassword));
    }

    public void ensureCanBeDeleted() {
        if (role == Role.ADMIN) {
            throw new IllegalStateException("Administrators cannot delete their own account. "
                    + "Ask another administrator to demote you first.");
        }
    }


    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public Role getRole() {
        return role;
    }


    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {

        return List.of(
                new SimpleGrantedAuthority("ROLE_" + role.name())
        );
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return this.email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }
    public void revokeAllTokens() {
        this.tokenVersion++;
    }

}