package hr.bill.spring_bill.config.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Binds the {@value #HEADER} request header to {@link TenantContext} for the whole request. Ordered
 * after Spring Security's filter chain (-100) so unauthenticated requests still get a 401, not a 400.
 * The admin tenant API ({@value #TENANT_API}) ignores the header: {@code POST /tenant} needs no tenant and
 * {@code /tenant/{tenantId}/**} binds the path id. Binding here, not in the controller, matters: open-in-view opens
 * the Hibernate session (and fixes its tenant) before the controller runs.
 * The header must name the caller's own tenant ({@link UserTenantResolver}), otherwise the request is
 * rejected with 403. The tenant API is exempt: it is ADMIN-only and manages any tenant.
 */
@Component
@Order(0)
public class TenantFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Tenant-Id";

    private static final String TENANT_API = "/tenant";

    private static final List<String> EXCLUDED_PREFIXES = List.of("/actuator", "/swagger-ui", "/v3/api-docs", "/scalar");

    private final UserTenantResolver userTenants;

    public TenantFilter(UserTenantResolver userTenants) {
        this.userTenants = userTenants;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return path.equals(TENANT_API) || EXCLUDED_PREFIXES.stream().anyMatch(path::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = path(request);
        if (path.startsWith(TENANT_API + "/")) {
            Optional<UUID> tenantId = parseTenantId(path.substring(TENANT_API.length() + 1).split("/", 2)[0]);
            if (tenantId.isEmpty()) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Tenant id in the path must be a UUID");
                return;
            }
            try (TenantContext.Scope ignored = TenantContext.bind(tenantId.get())) {
                chain.doFilter(request, response);
            }
            return;
        }
        Optional<UUID> tenantId = parseTenantId(request.getHeader(HEADER));
        if (tenantId.isEmpty()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Header " + HEADER + " is required and must be a UUID");
            return;
        }
        if (!belongsToCaller(tenantId.get())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Tenant " + tenantId.get() + " is not yours");
            return;
        }
        try (TenantContext.Scope ignored = TenantContext.bind(tenantId.get())) {
            chain.doFilter(request, response);
        }
    }

    private boolean belongsToCaller(UUID tenantId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Jwt jwt
                && userTenants.tenantOf(jwt).filter(tenantId::equals).isPresent();
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private static Optional<UUID> parseTenantId(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            UUID tenantId = UUID.fromString(value.trim());
            return tenantId.equals(TenantIdentifierResolver.NO_TENANT) ? Optional.empty() : Optional.of(tenantId);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
