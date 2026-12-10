package kr.co.eduinsoft.eduops.security.rbac;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

@Component
public class PermissionGuardInterceptor implements HandlerInterceptor {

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
        if (perm == null) {
            return true;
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
                    Map.of("path", request.getRequestURI(), "method", request.getMethod())
            );
            throw new AccessDeniedException("Missing permission " + perm.resource() + ":" + perm.action());
        }
        return true;
    }
}
