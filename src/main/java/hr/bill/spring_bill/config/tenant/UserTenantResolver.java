package hr.bill.spring_bill.config.tenant;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;
import java.util.UUID;

/**
 * The tenant a signed-in user belongs to. {@link TenantFilter} rejects a request whose
 * {@value TenantFilter#HEADER} names any other tenant, so a valid token can't be used to reach
 * another tenant's data by editing the header.
 */
public interface UserTenantResolver {

    /** User pool attribute (and token claim) holding the user's tenant id. */
    String TENANT_ATTRIBUTE = "custom:tenant-id";

    /** Empty when the user has no tenant (or it isn't a UUID): such users can't call tenant-scoped APIs. */
    Optional<UUID> tenantOf(Jwt jwt);

    static Optional<UUID> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
