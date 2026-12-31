package dev.Tributino.FinSight.controller;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.user.RegisterRequest;
import dev.Tributino.FinSight.dto.user.RegistrationResponse;
import dev.Tributino.FinSight.dto.user.UpdateUserRequest;
import dev.Tributino.FinSight.dto.user.UserResponse;
import dev.Tributino.FinSight.service.AuthRateLimitService;
import dev.Tributino.FinSight.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private static final String REGISTER_MESSAGE =
            "If the email can be registered, you will receive instructions shortly.";

    private final UserService userService;
    private final AuthRateLimitService authRateLimitService;

    public UserController(UserService userService, AuthRateLimitService authRateLimitService) {
        this.userService = userService;
        this.authRateLimitService = authRateLimitService;
    }

    @SecurityRequirements
    @ApiResponse(responseCode = "202", description = "Resposta igual para e-mail novo ou ja cadastrado", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<RegistrationResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        authRateLimitService.checkRegister(httpRequest.getRemoteAddr());
        userService.register(request);

        return ResponseEntity.accepted().body(new RegistrationResponse(REGISTER_MESSAGE));
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser(
            @AuthenticationPrincipal User loggedUser
    ) {
        return ResponseEntity.ok(userService.findById(loggedUser.getId()));
    }

    @PatchMapping("/me")
    public ResponseEntity<UserResponse> update(
            @Valid @RequestBody UpdateUserRequest request,
            @AuthenticationPrincipal User loggedUser
    ) {
        return ResponseEntity.ok(userService.update(loggedUser, request));
    }

    @ApiResponse(responseCode = "204", description = "Usuario e dados removidos")
    @DeleteMapping("/me")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal User loggedUser
    ) {
        userService.delete(loggedUser);

        return ResponseEntity.noContent().build();
    }
}