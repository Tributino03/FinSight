package dev.Tributino.FinSight.config;

import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.service.RateLimitMetrics;
import dev.Tributino.FinSight.service.RateLimiterService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig {

    @Bean
    public UserRateLimitFilter userRateLimitFilter(
            RateLimiterService limiter,
            RateLimitProperties props,
            RateLimitMetrics metrics,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {

        return new UserRateLimitFilter(limiter, props, metrics, exceptionResolver);
    }

    /**
     * Todo Filter vira bean => o Spring Boot o registra sozinho no container servlet (fora da ordem
     * da cadeia do Spring Security). Desabilitamos o registro automático: o filtro só roda onde o
     * SecurityConfig o posiciona (addFilterAfter).
     */
    @Bean
    public FilterRegistrationBean<UserRateLimitFilter> userRateLimitFilterRegistration(
            UserRateLimitFilter filter) {

        FilterRegistrationBean<UserRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}