package com.lasttrainhome.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
class SecurityConfig {

    /** These endpoints are served on a separate port that listens only on the machine itself. */
    @Bean
    @Order(1)
    SecurityFilterChain managementEndpoints(HttpSecurity http) throws Exception {
        return http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain api(HttpSecurity http, WebProperties web,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/livez", "/readyz", "/api/csrf", "/api/dataset", "/api/stations",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/groups", "/api/groups/*/members",
                                "/api/groups/*/invitation/preview").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                // The credential travels in a cookie, so every request that changes something needs a CSRF token too.
                // Only /api/csrf makes a token. If every answer did, two first requests at the same time would each make
                // their own, and a browser could keep sending one in the cookie and the other in the header.
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens(web))
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .cors(cors -> { })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .addFilterBefore(new CredentialFilter(), AuthorizationFilter.class)
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, problem) ->
                                errors.resolveException(request, response, null, problem))
                        .accessDeniedHandler((request, response, problem) ->
                                errors.resolveException(request, response, null, problem)))
                .build();
    }

    /** The frontend must read this cookie to copy its value into a header, so it cannot be HttpOnly. */
    private static CookieCsrfTokenRepository csrfTokens(WebProperties web) {
        CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> cookie.path("/").secure(web.secureCookies()).sameSite("Strict"));
        return tokens;
    }

    /** Without configured origins, no other site may read a response. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(WebProperties web) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (!web.allowedOrigins().isEmpty()) {
            CorsConfiguration cors = new CorsConfiguration();
            cors.setAllowedOrigins(web.allowedOrigins());
            cors.addAllowedMethod(HttpMethod.GET);
            cors.addAllowedMethod(HttpMethod.POST);
            cors.addAllowedMethod(HttpMethod.PUT);
            cors.addAllowedMethod(HttpMethod.DELETE);
            cors.addAllowedHeader(HttpHeaders.CONTENT_TYPE);
            cors.addAllowedHeader(HttpHeaders.IF_MATCH);
            cors.addAllowedHeader("X-XSRF-TOKEN");
            cors.addExposedHeader(HttpHeaders.ETAG);
            cors.addExposedHeader(HttpHeaders.RETRY_AFTER);
            cors.setAllowCredentials(true);
            source.registerCorsConfiguration("/api/**", cors);
        }
        return source;
    }
}
