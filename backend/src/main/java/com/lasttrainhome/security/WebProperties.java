package com.lasttrainhome.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param frontendUrl where people open the application, used in invitation links
 * @param secureCookies whether cookies are sent only over HTTPS, which must be true outside local development
 * @param allowedOrigins other origins that may call the API from a browser, normally none
 * @param maxBodyBytes the largest request body to accept
 * @param createLimit groups that one address may create per minute
 * @param joinLimit invitations that one address may look at or use per minute
 * @param planLimit plans that one person may ask for per minute
 */
@ConfigurationProperties("web")
public record WebProperties(String frontendUrl, boolean secureCookies, List<String> allowedOrigins, int maxBodyBytes,
        int createLimit, int joinLimit, int planLimit) {

    public WebProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
