package hr.bill.spring_bill.clients.f1_web;

import feign.RequestInterceptor;
import hr.bill.spring_bill.model.TenantApiKeyEntity;
import hr.bill.spring_bill.service.TenantApiKeyService;
import org.springframework.context.annotation.Bean;

import java.nio.charset.StandardCharsets;

public class F1WebClientConfig {

    @Bean
    public RequestInterceptor f1WebAuthInterceptor(TenantApiKeyService tenantApiKeyService) {
        return template -> template.header("Authorization", tenantApiKeyService.require("F1 web", TenantApiKeyEntity::getF1WebApiKey));
    }

    /**
     * F1 (IIS) rejects body-less POSTs such as /storno and /fiscalize with 411 Length Required.
     * Feign's default client only sends Content-Length when a body is present, so give those
     * requests an empty body to force "Content-Length: 0".
     */
    @Bean
    public RequestInterceptor f1WebEmptyBodyInterceptor() {
        return template -> {
            String method = template.method();
            if (template.body() == null && ("POST".equals(method) || "PUT".equals(method))) {
                template.body(new byte[0], StandardCharsets.UTF_8);
                template.header("Content-Length", "0");
            }
        };
    }
}
