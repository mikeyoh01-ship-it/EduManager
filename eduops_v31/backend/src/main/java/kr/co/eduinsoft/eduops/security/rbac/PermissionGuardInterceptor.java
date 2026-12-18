package kr.co.eduinsoft.eduops.security.rbac;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.security.auth.AuthController;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.Set;

@Component
public class PermissionGuardInterceptor implements HandlerInterceptor {

    // Authentication endpoints use the security filter chain rather than business permissions.
    private static final Set<String> AUTH_ROUTES = Set.of(
            "GET /api/auth/csrf", "POST /api/auth/login", "POST /api/auth/logout",
            "GET /api/auth/me", "POST /api/auth/change-password");

    private final AuditService auditService;

    public PermissionGuardInterceptor(AuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequirePermission perm = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (perm == null) {
            perm = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String route = pattern == null ? "unmapped" : pattern.toString();
        if (perm == null) {
            String method = "HEAD".equals(request.getMethod()) ? "GET" : request.getMethod();
            if (AuthController.class.isAssignableFrom(handlerMethod.getBeanType())
                    && AUTH_ROUTES.contains(method + " " + route)) {
                return true;
            }
            throw new AccessDeniedException("API permission not configured");
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof EduUserPrincipal principal)) {
            throw new AccessDeniedException("Authentication principal missing");
        }

        if (!principal.hasPermission(perm.resource(), perm.action())) {
            auditService.record(
                    principal.getId(),
                    principal.getLoginId(),
                    "ACCESS_DENIED",
                    perm.resource(),
                    perm.action(),
                    "DENIED",
                    Map.of("path", route, "method", request.getMethod())
            );
            throw new AccessDeniedException("Missing permission " + perm.resource() + ":" + perm.action());
        }
        return true;
    }
}
