package com.lasttrainhome.security;

import com.lasttrainhome.groups.Secrets;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

/**
 * Turns the credential cookie into an authentication whose name is the credential's hash.
 *
 * <p>This shows only that a credential was sent. What it allows depends on the group and can change
 * at any moment, so the group service decides that inside the transaction that uses it.
 */
final class CredentialFilter extends OncePerRequestFilter {

    private static final Pattern CREDENTIAL = Pattern.compile("[A-Za-z0-9_-]{43}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Cookie cookie = WebUtils.getCookie(request, GroupCookie.NAME);
        if (cookie != null && CREDENTIAL.matcher(cookie.getValue()).matches()) {
            Authentication holder =
                    new PreAuthenticatedAuthenticationToken(Secrets.hash(cookie.getValue()), "", List.of());
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(holder);
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
