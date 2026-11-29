package hr.bill.spring_bill.config.tenant;

import hr.bill.spring_bill.config.SecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;

import java.time.Clock;

@Configuration
public class UserTenantConfig {

    /** With {@code bill.security.user-pool-id} set (AWS), tenants come from Cognito; otherwise from the token. */
    @Bean
    public UserTenantResolver userTenantResolver(SecurityProperties security) {
        if (!security.hasUserPool()) {
            return new ClaimUserTenantResolver();
        }
        // Region and credentials from the environment (the ECS task role), like the SQS client.
        return new CognitoUserTenantResolver(CognitoIdentityProviderClient.create(), security.userPoolId(), Clock.systemUTC());
    }
}
