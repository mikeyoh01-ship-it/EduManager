package kr.co.eduinsoft.eduops.security.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import kr.co.eduinsoft.eduops.common.api.ApiErrorResponse;
import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

@Component
public class AuthVersionValidationFilter extends OncePerRequestFilter {

    private static final Set<String> PASSWORD_CHANGE_EXEMPT_PATHS = Set.of(
            "/api/auth/csrf",
            "/api/auth/login",
            "/api/auth/logout",
            "/api/auth/me",
            "/api/auth/change-password"
    );

    private final SecurityUserMapper userMapper;
    private final ObjectMapper objectMapper;

    public AuthVersionValidationFilter(SecurityUserMapper userMapper, ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof EduUserPrincipal principal) {
            EmployeeUser current = userMapper.findById(principal.getId());
            if (current == null || !current.active() || current.authVersion() != principal.getAuthVersion()) {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "SESSION_INVALIDATED", "세션이 만료되었거나 권한이 변경되었습니다. 다시 로그인해 주세요.");
                return;
            }
            String uri = request.getRequestURI();
            if (current.mustChangePassword() && uri != null && uri.startsWith("/api/") && !PASSWORD_CHANGE_EXEMPT_PATHS.contains(uri)) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "초기 비밀번호 변경 후 이용할 수 있습니다.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String requestId = MDC.get("requestId");
        ApiErrorResponse payload = new ApiErrorResponse(code, message, Map.of(), requestId == null ? "" : requestId);
        response.getWriter().write(objectMapper.writeValueAsString(payload));
    }
}
