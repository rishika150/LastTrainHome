package com.lasttrainhome.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.OptionalLong;
import java.util.function.Function;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Limits the requests that create data or need a lot of work. The limits apply before a request body
 * is read, so invalid requests count as well.
 */
@Configuration
class RateLimitConfig implements WebMvcConfigurer {

    private static final int MAX_KEYS = 10_000;

    private final WebProperties web;
    private final Clock clock;

    RateLimitConfig(WebProperties web, Clock clock) {
        this.web = web;
        this.clock = clock;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(limit(web.createLimit(), HttpServletRequest::getRemoteAddr)).addPathPatterns("/api/groups");
        registry.addInterceptor(limit(web.joinLimit(), HttpServletRequest::getRemoteAddr))
                .addPathPatterns("/api/groups/*/members", "/api/groups/*/invitation/preview");
        // This address needs a credential, so people who share an internet connection do not share a limit.
        registry.addInterceptor(limit(web.planLimit(), HttpServletRequest::getRemoteUser))
                .addPathPatterns("/api/groups/*/recommendations");
    }

    private HandlerInterceptor limit(int limit, Function<HttpServletRequest, String> key) {
        RateLimiter limiter = new RateLimiter(limit, MAX_KEYS, clock);
        return new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                OptionalLong wait = limiter.tryRequest(key.apply(request));
                if (wait.isPresent()) {
                    throw new TooManyRequestsException(wait.getAsLong());
                }
                return true;
            }
        };
    }
}
