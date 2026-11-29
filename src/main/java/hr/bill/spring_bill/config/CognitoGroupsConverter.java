package hr.bill.spring_bill.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Maps Cognito user pool groups ({@code cognito:groups}) to {@code ROLE_<group>} authorities, so
 * {@code hasRole('ADMIN')} matches the ADMIN group. The default {@code SCOPE_*} authorities are kept.
 */
public class CognitoGroupsConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    public static final String GROUPS_CLAIM = "cognito:groups";

    private final JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        List<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
        if (jwt.getClaim(GROUPS_CLAIM) instanceof Collection<?> groups) {
            groups.forEach(group -> authorities.add(new SimpleGrantedAuthority("ROLE_" + group)));
        }
        return authorities;
    }
}
