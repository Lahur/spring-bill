package hr.bill.spring_bill.config.tenant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AdminGetUserResponse;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UserNotFoundException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Looks the user's {@value UserTenantResolver#TENANT_ATTRIBUTE} up in the Cognito user pool
 * ({@code AdminGetUser}), since Cognito access tokens can't carry custom attributes. Results are
 * cached per user for {@link #TTL}, so a changed or removed tenant takes effect within that time.
 */
@Slf4j
public class CognitoUserTenantResolver implements UserTenantResolver {

    static final Duration TTL = Duration.ofMinutes(5);

    /** Bounds the cache; past it, the whole cache is dropped (it only ever holds active users). */
    private static final int MAX_ENTRIES = 10_000;

    private record Entry(Optional<UUID> tenantId, Instant expiresAt) {
    }

    private final CognitoIdentityProviderClient cognito;
    private final String userPoolId;
    private final Clock clock;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public CognitoUserTenantResolver(CognitoIdentityProviderClient cognito, String userPoolId, Clock clock) {
        this.cognito = cognito;
        this.userPoolId = userPoolId;
        this.clock = clock;
    }

    @Override
    public Optional<UUID> tenantOf(Jwt jwt) {
        // Access tokens carry the user pool username ("username"); with email sign-in it equals "sub".
        String username = Optional.ofNullable(jwt.getClaimAsString("username")).orElse(jwt.getSubject());
        if (username == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Entry cached = cache.get(username);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.tenantId();
        }
        Optional<UUID> tenantId = lookUp(username);
        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        cache.put(username, new Entry(tenantId, now.plus(TTL)));
        return tenantId;
    }

    private Optional<UUID> lookUp(String username) {
        AdminGetUserResponse user;
        try {
            user = cognito.adminGetUser(request -> request.userPoolId(userPoolId).username(username));
        } catch (UserNotFoundException e) {
            log.warn("Token user {} not found in user pool {}", username, userPoolId);
            return Optional.empty();
        }
        Optional<UUID> tenantId = user.userAttributes().stream()
                .filter(attribute -> TENANT_ATTRIBUTE.equals(attribute.name()))
                .map(AttributeType::value)
                .findFirst()
                .flatMap(UserTenantResolver::parse);
        if (tenantId.isEmpty()) {
            log.warn("User {} has no valid {} attribute", username, TENANT_ATTRIBUTE);
        }
        return tenantId;
    }
}
