package hr.bill.spring_bill.config.tenant;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AdminGetUserResponse;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UserNotFoundException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CognitoUserTenantResolverTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final CognitoIdentityProviderClient cognito = mock(CognitoIdentityProviderClient.class);

    private static Jwt token(String username) {
        return Jwt.withTokenValue("t").header("alg", "none").subject(username).claim("username", username).build();
    }

    private static AdminGetUserResponse userWith(String tenantId) {
        return AdminGetUserResponse.builder()
                .userAttributes(AttributeType.builder().name(UserTenantResolver.TENANT_ATTRIBUTE).value(tenantId).build())
                .build();
    }

    @SuppressWarnings("unchecked")
    private void cognitoReturns(AdminGetUserResponse response) {
        when(cognito.adminGetUser(any(Consumer.class))).thenReturn(response);
    }

    @Test
    void readsTenantAttributeAndCachesIt() {
        cognitoReturns(userWith(TENANT.toString()));
        var resolver = new CognitoUserTenantResolver(cognito, "pool", Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        assertThat(resolver.tenantOf(token("alice"))).contains(TENANT);
        assertThat(resolver.tenantOf(token("alice"))).contains(TENANT);

        verify(cognito, times(1)).adminGetUser(any(Consumer.class));
    }

    @Test
    void looksUpAgainAfterTtl() {
        cognitoReturns(userWith(TENANT.toString()));
        var clock = new MutableClock();
        var resolver = new CognitoUserTenantResolver(cognito, "pool", clock);

        resolver.tenantOf(token("alice"));
        clock.now = clock.now.plus(CognitoUserTenantResolver.TTL).plusSeconds(1);
        resolver.tenantOf(token("alice"));

        verify(cognito, times(2)).adminGetUser(any(Consumer.class));
    }

    @Test
    void missingOrInvalidTenantIsEmpty() {
        cognitoReturns(userWith("not-a-uuid"));
        var resolver = new CognitoUserTenantResolver(cognito, "pool", Clock.systemUTC());

        assertThat(resolver.tenantOf(token("bob"))).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void unknownUserIsEmpty() {
        when(cognito.adminGetUser(any(Consumer.class))).thenThrow(UserNotFoundException.builder().message("gone").build());
        var resolver = new CognitoUserTenantResolver(cognito, "pool", Clock.systemUTC());

        assertThat(resolver.tenantOf(token("carol"))).isEmpty();
    }

    private static final class MutableClock extends Clock {
        Instant now = Instant.EPOCH;

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
