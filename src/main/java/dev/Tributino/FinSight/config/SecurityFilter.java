package dev.Tributino.FinSight.config;

import com.auth0.jwt.interfaces.DecodedJWT;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.exception.ServiceUnavailableException;
import dev.Tributino.FinSight.repository.UserRepository;
import dev.Tributino.FinSight.service.TokenBlacklistService;
import dev.Tributino.FinSight.service.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

@Component
public class SecurityFilter extends OncePerRequestFilter {

    private final TokenService tokenService;
    private final TokenBlacklistService blacklistService;
    private final UserRepository userRepository;
    private final HandlerExceptionResolver exceptionResolver;

    public SecurityFilter(
            TokenService tokenService,
            TokenBlacklistService blacklistService,
            UserRepository userRepository,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver
    ) {
        this.tokenService = tokenService;
        this.blacklistService = blacklistService;
        this.userRepository = userRepository;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String token = recoverToken(request);

        if (token != null) {
            DecodedJWT jwt = tokenService.decodeToken(token);

            if (jwt != null) {
                try {
                    if (!blacklistService.isRevoked(jwt.getId())) {
                        authenticate(jwt, request);
                    }
                } catch (ServiceUnavailableException ex) {
                    SecurityContextHolder.clearContext();
                    exceptionResolver.resolveException(request, response, null, ex);
                    return;
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private void authenticate(DecodedJWT jwt, HttpServletRequest request) {
        Long userId = parseUserId(jwt.getSubject());

        if (userId == null) {
            return;
        }

        userRepository.findById(userId)
                .filter(User::isEnabled)
                .filter(user -> isTokenVersionValid(jwt, user))
                .ifPresent(user -> {
                    var authentication = new UsernamePasswordAuthenticationToken(
                            user, null, user.getAuthorities()
                    );
                    authentication.setDetails(
                            new WebAuthenticationDetailsSource().buildDetails(request)
                    );
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                });
    }

    private boolean isTokenVersionValid(DecodedJWT jwt, User user) {
        Integer tokenVersion = jwt.getClaim("tokenVersion").asInt();
        return tokenVersion != null && tokenVersion == user.getTokenVersion();
    }

    private String recoverToken(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }

        return authHeader.substring(7);
    }

    private Long parseUserId(String subject) {
        if (subject == null || subject.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(subject);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}