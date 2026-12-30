package hr.bill.spring_bill.web;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Checks the {@code @PreAuthorize} rule of every endpoint, so one added without a rule fails here. */
class RoleAccessTest {

    private static final Set<String> EVERYONE = Set.of("ADMIN", "ADMINISTRATION", "MANAGER");

    /** Endpoints that differ from the default of ADMIN and ADMINISTRATION, by controller or by single method. */
    private static final Map<String, Set<String>> EXCEPTIONS = Map.of(
            "TenantController", Set.of("ADMIN"),
            "BusinessEntityController", EVERYONE,
            "BillDraftController.getAll", EVERYONE,
            "BillDraftController.getById", EVERYONE,
            "BillDraftController", Set.of("ADMIN", "MANAGER"));

    private final PreAuthorizeAuthorizationManager preAuthorize = new PreAuthorizeAuthorizationManager();

    @TestFactory
    Stream<DynamicTest> everyEndpointAllowsExactlyItsRoles() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        return scanner.findCandidateComponents("hr.bill.spring_bill").stream()
                .map(bean -> ClassUtils.resolveClassName(bean.getBeanClassName(), null))
                .flatMap(controller -> Arrays.stream(controller.getDeclaredMethods())
                        .filter(method -> AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class))
                        .map(method -> DynamicTest.dynamicTest(controller.getSimpleName() + "." + method.getName(),
                                () -> assertThat(allowedRoles(controller, method)).isEqualTo(expectedRoles(controller, method)))));
    }

    private static Set<String> expectedRoles(Class<?> controller, Method method) {
        String name = controller.getSimpleName();
        return EXCEPTIONS.getOrDefault(name + "." + method.getName(),
                EXCEPTIONS.getOrDefault(name, Set.of("ADMIN", "ADMINISTRATION")));
    }

    private Set<String> allowedRoles(Class<?> controller, Method method) {
        SimpleMethodInvocation call = new SimpleMethodInvocation(mock(controller), method, new Object[method.getParameterCount()]);
        assertThat(isAllowed(call, "OTHER")).as("a user without any of the roles").isFalse();
        return EVERYONE.stream().filter(role -> isAllowed(call, role)).collect(Collectors.toSet());
    }

    private boolean isAllowed(SimpleMethodInvocation call, String role) {
        AuthorizationResult result = preAuthorize.authorize(() -> new TestingAuthenticationToken("user", null, "ROLE_" + role), call);
        assertThat(result).as("@PreAuthorize on the method or its controller").isNotNull();
        return result.isGranted();
    }
}
