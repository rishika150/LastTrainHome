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
    private static final int PLANNERS_PER_ADDRESS = 10;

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
        // Credentials are checked later, so invented ones must not get a new limit each time. People who
        // share an internet connection share this one, so it is higher.
        registry.addInterceptor(limit(PLANNERS_PER_ADDRESS * web.planLimit(), HttpServletRequest::getRemoteAddr))
                .addPathPatterns("/api/groups/*/recommendations");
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
