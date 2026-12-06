package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.service.AuthRateLimitService;
import dev.Tributino.FinSight.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final AuthRateLimitService authRateLimitService;

    public UserController(UserService userService, AuthRateLimitService authRateLimitService) {
        this.userService = userService;
        this.authRateLimitService = authRateLimitService;
    }

    @PostMapping
    public ResponseEntity<UserResponse> create(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        authRateLimitService.checkRegister(httpRequest.getRemoteAddr());

        UserResponse response = userService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser(
            @AuthenticationPrincipal User loggedUser
    ) {
        return ResponseEntity.ok(
                userService.findById(loggedUser.getId())
        );
    }

    @PatchMapping("/me")
    public ResponseEntity<UserResponse> update(
            @Valid @RequestBody UpdateUserRequest request,
            @AuthenticationPrincipal User loggedUser
    ) {
        return ResponseEntity.ok(
                userService.update(loggedUser, request)
        );
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal User loggedUser
    ) {
        userService.delete(loggedUser);

        return ResponseEntity.noContent().build();
    }
}