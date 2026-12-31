package dev.Tributino.FinSight.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI finSightOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FinSight API")
                        .version("v1")
                        .description("""
                                API de financas pessoais.

                                Para testar: cadastre em POST /api/users, faca login em POST /api/auth/login, \
                                clique em Authorize e cole somente o token (sem "Bearer"). \
                                O token vale por 2 horas.

                                Erros seguem o formato {status, message, timestamp}."""))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}