package dev.Tributino.FinSight.config;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.service.RateLimitMetrics;
import dev.Tributino.FinSight.service.RateLimiterService;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * Limite geral por usuário autenticado (token bucket). Roda DEPOIS do SecurityFilter (JWT), quando o
 * SecurityContext já tem o usuário. Requisições não autenticadas passam direto: elas são cobertas
 * pelos limites por IP/conta dos endpoints de autenticação.
 *
 * Exceções lançadas em filtros NÃO chegam ao @RestControllerAdvice; por isso delegamos ao
 * HandlerExceptionResolver, que as encaminha ao GlobalExceptionHandler (formato de erro único).
 *
 * Não é @Component de propósito: é declarado em RateLimitConfig com o registro automático desativado,
 * para rodar apenas onde o SecurityConfig o posiciona.
 */
public class UserRateLimitFilter extends OncePerRequestFilter {

    private final RateLimiterService limiter;
    private final RateLimitProperties props;
    private final RateLimitMetrics metrics;
    private final HandlerExceptionResolver exceptionResolver;

    public UserRateLimitFilter(RateLimiterService limiter,
                               RateLimitProperties props,
                               RateLimitMetrics metrics,
                               HandlerExceptionResolver exceptionResolver) {
        this.limiter = limiter;
        this.props = props;
        this.metrics = metrics;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String userKey = resolveUserKey();
        if (userKey == null) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Decision decision = limiter.consumeToken("rate:user:" + userKey, props.general(), 1);
            if (!decision.allowed()) {
                metrics.blocked("general");
                throw new TooManyRequestsException(decision.retryAfterSeconds());
            }
        } catch (TooManyRequestsException | RateLimiterUnavailableException ex) {
            exceptionResolver.resolveException(request, response, null, ex);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveUserKey() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }

        if (authentication.getPrincipal() instanceof User user && user.getId() != null) {
            return "id:" + user.getId();
        }

        return "name:" + authentication.getName();
    }
}
