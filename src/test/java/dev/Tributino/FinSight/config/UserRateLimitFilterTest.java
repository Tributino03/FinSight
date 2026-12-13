package dev.Tributino.FinSight.config;

import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Bucket;
import dev.Tributino.FinSight.dto.ratelimiter.RateLimitProperties.Rule;
import dev.Tributino.FinSight.exception.RateLimiterUnavailableException;
import dev.Tributino.FinSight.exception.TooManyRequestsException;
import dev.Tributino.FinSight.service.RateLimitMetrics;
import dev.Tributino.FinSight.service.RateLimiterService;
import dev.Tributino.FinSight.service.RateLimiterService.Decision;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserRateLimitFilter Tests")
class UserRateLimitFilterTest {

    private static final Bucket BUCKET = new Bucket(20, 60, Duration.ofMinutes(1), false);

    @Mock
    private RateLimiterService limiter;

    @Mock
    private HandlerExceptionResolver exceptionResolver;

    private SimpleMeterRegistry registry;
    private UserRateLimitFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private MockFilterChain chain;

    @BeforeEach
    void setUp() {
        Rule rule = new Rule(5, Duration.ofMinutes(15), true);
        RateLimitProperties props = new RateLimitProperties(rule, rule, rule, rule, rule, rule, rule, rule, BUCKET);

        registry = new SimpleMeterRegistry();
        filter = new UserRateLimitFilter(limiter, props, new RateLimitMetrics(registry), exceptionResolver);

        request = new MockHttpServletRequest("GET", "/api/accounts");
        response = new MockHttpServletResponse();
        chain = new MockFilterChain();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(Long userId) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, AuthorityUtils.NO_AUTHORITIES));
    }

    @Nested
    @DisplayName("requests that must skip the limiter")
    class SkippedRequests {

        @Test
        @DisplayName("should skip unauthenticated requests without touching the limiter")
        void shouldSkipUnauthenticatedRequests() throws Exception {
            filter.doFilter(request, response, chain);

            assertThat(chain.getRequest()).isNotNull();
            verify(limiter, never()).consumeToken(anyString(), any(), anyInt());
        }

        @Test
        @DisplayName("should skip anonymous authentication")
        void shouldSkipAnonymousAuthentication() throws Exception {
            SecurityContextHolder.getContext().setAuthentication(
                    new AnonymousAuthenticationToken(
                            "key", "anonymous", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

            filter.doFilter(request, response, chain);

            assertThat(chain.getRequest()).isNotNull();
            verify(limiter, never()).consumeToken(anyString(), any(), anyInt());
        }

        @Test
        @DisplayName("should skip CORS preflight (OPTIONS) even for authenticated users")
        void shouldSkipPreflight() throws Exception {
            request.setMethod("OPTIONS");

            filter.doFilter(request, response, chain);

            assertThat(chain.getRequest()).isNotNull();
            verify(limiter, never()).consumeToken(anyString(), any(), anyInt());
        }
    }

    @Nested
    @DisplayName("authenticated requests")
    class AuthenticatedRequests {

        @Test
        @DisplayName("should use the authenticated user id as the bucket key and continue when allowed")
        void shouldContinueWhenAllowed() throws Exception {
            authenticateAs(7L);
            when(limiter.consumeToken("rate:user:id:7", BUCKET, 1)).thenReturn(Decision.allow());

            filter.doFilter(request, response, chain);

            assertThat(chain.getRequest()).isNotNull();
            verify(exceptionResolver, never()).resolveException(any(), any(), any(), any());
        }

        @Test
        @DisplayName("should delegate a TooManyRequestsException to the resolver, stop the chain and count the block")
        void shouldDelegateTooManyRequestsToResolver() throws Exception {
            authenticateAs(7L);
            when(limiter.consumeToken(eq("rate:user:id:7"), eq(BUCKET), eq(1))).thenReturn(Decision.deny(42));

            filter.doFilter(request, response, chain);

            ArgumentCaptor<Exception> captor = ArgumentCaptor.forClass(Exception.class);
            verify(exceptionResolver).resolveException(any(), any(), isNull(), captor.capture());

            assertThat(captor.getValue()).isInstanceOf(TooManyRequestsException.class);
            assertThat(((TooManyRequestsException) captor.getValue()).getRetryAfterSeconds()).isEqualTo(42);
            assertThat(chain.getRequest()).as("the request must not reach the controller").isNull();
            assertThat(registry.get("finsight.ratelimit.blocked").tag("limit", "general").counter().count())
                    .isEqualTo(1.0);
        }

        @Test
        @DisplayName("should delegate a fail-closed outage to the resolver and stop the chain")
        void shouldDelegateUnavailableToResolver() throws Exception {
            authenticateAs(7L);
            when(limiter.consumeToken(anyString(), any(Bucket.class), anyInt()))
                    .thenThrow(new RateLimiterUnavailableException(new RuntimeException("redis down")));

            filter.doFilter(request, response, chain);

            ArgumentCaptor<Exception> captor = ArgumentCaptor.forClass(Exception.class);
            verify(exceptionResolver).resolveException(any(), any(), isNull(), captor.capture());

            assertThat(captor.getValue()).isInstanceOf(RateLimiterUnavailableException.class);
            assertThat(chain.getRequest()).isNull();
        }
    }
}