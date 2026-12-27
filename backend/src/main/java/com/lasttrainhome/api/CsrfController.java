package com.lasttrainhome.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Security")
class CsrfController {

    /** Reading the token makes Spring Security write its cookie. */
    @GetMapping("/api/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Get a CSRF token", description = "Sets the XSRF-TOKEN cookie. "
            + "Send its value in the X-XSRF-TOKEN header with every request that changes something")
    void token(@Parameter(hidden = true) CsrfToken token) {
        token.getToken();
    }
}
