package hr.bill.spring_bill.config.tenant;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the tenant from the token's {@value UserTenantResolver#TENANT_ATTRIBUTE} claim. Used when no
 * user pool is configured (tests, local issuers that put the claim in the access token). Cognito
 * access tokens don't carry custom attributes, so on AWS this would reject everyone; there
 * {@link CognitoUserTenantResolver} is used instead.
 */
public class ClaimUserTenantResolver implements UserTenantResolver {

    @Override
    public Optional<UUID> tenantOf(Jwt jwt) {
        return UserTenantResolver.parse(jwt.getClaimAsString(TENANT_ATTRIBUTE));
    }
}
