package hr.bill.spring_bill.config;

import hr.bill.spring_bill.config.tenant.TenantFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Lets Swagger UI and Scalar take the access token and tenant once and send them with every request. */
@Configuration
public class OpenApiConfig {

    private static final String TOKEN = "access-token";
    private static final String TENANT = "tenant-id";

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .components(new Components()
                        .addSecuritySchemes(TOKEN, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                                .description("Cognito access token, without the \"Bearer\" prefix"))
                        .addSecuritySchemes(TENANT, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name(TenantFilter.HEADER)
                                .description("Id of the caller's tenant; the /tenant endpoints ignore it")))
                // One requirement with both schemes: they're sent together.
                .addSecurityItem(new SecurityRequirement().addList(TOKEN).addList(TENANT));
    }
}
