package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.dto.user.LoginRequest;
import dev.Tributino.FinSight.dto.user.TokenResponse;
import dev.Tributino.FinSight.service.AuthRateLimitService;
import dev.Tributino.FinSight.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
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

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimitService.checkLogin(httpRequest.getRemoteAddr(), request.email());

        String token;
        try {
            token = authService.login(request.email(), request.password());
        } catch (AuthenticationException ex) {
            rateLimitService.recordLoginFailure(request.email());
            throw ex;
        }

        rateLimitService.recordLoginSuccess(request.email());
        return ResponseEntity.ok(new TokenResponse(token));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader("Authorization") String authHeader) {
        if (authHeader.startsWith("Bearer ")) {
            authService.logout(authHeader.substring(7));
        }
        return ResponseEntity.noContent().build();
    }
}