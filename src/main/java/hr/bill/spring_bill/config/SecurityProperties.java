package hr.bill.spring_bill.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * {@code clientIds}: Cognito app client ids whose access tokens are accepted (the token's
 * {@code client_id} claim). On AWS the stack sets {@code BILL_SECURITY_CLIENTIDS}, comma-separated.
 * {@code userPoolId}: the Cognito user pool the users' tenants are looked up in
 * ({@code BILL_SECURITY_USERPOOLID}); unset, the tenant is read from the token instead.
 */
@ConfigurationProperties(prefix = "bill.security")
public record SecurityProperties(List<String> clientIds, String userPoolId) {

    public SecurityProperties {
        clientIds = clientIds == null ? List.of() : List.copyOf(clientIds);
    }

    public boolean hasUserPool() {
        return userPoolId != null && !userPoolId.isBlank();
    }
}
