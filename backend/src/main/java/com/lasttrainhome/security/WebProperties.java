package com.lasttrainhome.security;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param frontendUrl where people open the application, used in invitation links
 * @param secureCookies whether cookies are sent only over HTTPS, which only an application on localhost can turn off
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
        String host = URI.create(frontendUrl).getHost();
        if (!secureCookies && !"localhost".equals(host) && !"127.0.0.1".equals(host)) {
            throw new IllegalArgumentException(
                    "web.secure-cookies can be false only while web.frontend-url is on localhost, but it is " + frontendUrl);
        }
    }
}
