package dev.Tributino.FinSight.controller;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.Parameter;
import dev.Tributino.FinSight.dto.user.LoginRequest;
import dev.Tributino.FinSight.dto.user.TokenResponse;
import dev.Tributino.FinSight.service.AuthRateLimitService;
import dev.Tributino.FinSight.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimitService rateLimitService;

    public AuthController(AuthService authService, AuthRateLimitService rateLimitService) {
        this.authService = authService;
        this.rateLimitService = rateLimitService;
    }

    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Token JWT", useReturnTypeSchema = true)
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimitService.checkLogin(httpRequest.getRemoteAddr(), request.email());

        String token = authService.login(request.email(), request.password());

        rateLimitService.recordLoginSuccess(request.email());
        return ResponseEntity.ok(new TokenResponse(token));
    }

    @ApiResponse(responseCode = "204", description = "Token revogado")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Parameter(hidden = true) @RequestHeader("Authorization") String authHeader) {
        if (authHeader.startsWith("Bearer ")) {
            authService.logout(authHeader.substring(7));
        }
        return ResponseEntity.noContent().build();
    }
}