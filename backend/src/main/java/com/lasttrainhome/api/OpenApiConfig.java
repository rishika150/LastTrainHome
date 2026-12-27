package com.lasttrainhome.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfig {

    @Bean
    OpenAPI description() {
        return new OpenAPI().info(new Info().title("Last Train Home").version("1").description("""
                Finds the metro station that gives a group the most time together while everyone can still get home.

                Access to a group comes from a cookie that is set when creating or joining it. There are no accounts.
                Errors are problem documents (RFC 9457) with a code, and the request ID to quote when reporting one."""));
    }
}
