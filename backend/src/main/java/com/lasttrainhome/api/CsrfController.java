package com.lasttrainhome.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Security")
class CsrfController {

    record Token(String token) {}

    /**
     * Reading the token makes Spring Security write its cookie, unless the request already had one.
     * The answer repeats the value, because a page may still see an older cookie than the one its browser sends.
     */
    @GetMapping("/api/csrf")
    @Operation(summary = "Get a CSRF token", description = "Sets the XSRF-TOKEN cookie if there is none, and returns its value. "
            + "Send the value in the X-XSRF-TOKEN header with every request that changes something")
    Token token(@Parameter(hidden = true) CsrfToken token) {
        return new Token(token.getToken());
    }
}
