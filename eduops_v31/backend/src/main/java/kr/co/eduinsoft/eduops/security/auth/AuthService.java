package kr.co.eduinsoft.eduops.security.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {

    private final SecurityUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfTokenRepository csrfTokenRepository;
    private final AuditService auditService;
    private final EduOpsProperties properties;
    private final ConcurrentHashMap<String, IpFailureWindow> ipFailures = new ConcurrentHashMap<>();

    public AuthService(
            SecurityUserMapper userMapper,
            PasswordEncoder passwordEncoder,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository,
            AuditService auditService,
            EduOpsProperties properties
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
        this.auditService = auditService;
        this.properties = properties;
    }

    public AuthMeResponse login(String rawLoginId, String rawPassword, HttpServletRequest request, HttpServletResponse response) {
        String loginId = rawLoginId == null ? "" : rawLoginId.trim();
        String clientIp = extractClientIp(request);
        String ipKey = clientIp + "|" + loginId;

        int maxAttempts = properties.getSecurity().getMaxFailedAttempts();
        int lockMinutes = properties.getSecurity().getLockMinutes();
        OffsetDateTime now = OffsetDateTime.now();

        IpFailureWindow window = ipFailures.get(ipKey);
        if (window != null && window.lockedUntil() != null && window.lockedUntil().isAfter(now)) {
            auditService.record(null, loginId, "AUTH_LOGIN_LOCKED", "USER", loginId, "DENIED", Map.of("reason", "IP_LOCKOUT"));
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED", "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요.");
        }

        EmployeeUser user = userMapper.findByLoginId(loginId);
        if (user != null && user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
            auditService.record(user.id(), loginId, "AUTH_LOGIN_LOCKED", "USER", user.id().toString(), "DENIED", Map.of("reason", "USER_LOCKED"));
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED", "로그인 실패 횟수 초과로 일시 잠금되었습니다. 잠시 후 다시 시도해 주세요.");
        }

        if (user == null || !user.active() || !passwordEncoder.matches(rawPassword, user.passwordHash())) {
            recordFailure(ipKey, user, maxAttempts, lockMinutes, now, loginId);
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "아이디 또는 비밀번호가 올바르지 않습니다.");
        }

        ipFailures.remove(ipKey);
        userMapper.recordLoginSuccess(user.id());
        EmployeeUser refreshed = userMapper.findById(user.id());
        EduUserPrincipal principal = loadPrincipal(refreshed);

        request.getSession(true);
        request.changeSessionId();
        persistPrincipal(principal, request, response);

        // Rotate CSRF token on login
        CsrfToken freshCsrf = csrfTokenRepository.generateToken(request);
        csrfTokenRepository.saveToken(freshCsrf, request, response);

        auditService.record(principal.getId(), principal.getLoginId(), "AUTH_LOGIN", "USER", principal.getId().toString(), "SUCCESS", Map.of());
        return toMeResponse(principal);
    }

    public void logout(EduUserPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        if (principal != null) {
            auditService.record(principal.getId(), principal.getLoginId(), "AUTH_LOGOUT", "USER", principal.getId().toString(), "SUCCESS", Map.of());
        }
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        csrfTokenRepository.saveToken(null, request, response);
    }

    @Transactional
    public AuthMeResponse changePassword(
            EduUserPrincipal principal,
            String currentPassword,
            String newPassword,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        EmployeeUser user = userMapper.findById(principal.getId());
        if (user == null || !user.active()) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "유효하지 않은 계정입니다.");
        }
        if (!passwordEncoder.matches(currentPassword, user.passwordHash())) {
            auditService.record(principal.getId(), principal.getLoginId(), "AUTH_PASSWORD_CHANGE", "USER", principal.getId().toString(), "FAILURE", Map.of("reason", "CURRENT_PASSWORD_MISMATCH"));
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "현재 비밀번호가 일치하지 않습니다.", Map.of("currentPassword", "현재 비밀번호를 확인해 주세요."));
        }
        if (passwordEncoder.matches(newPassword, user.passwordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "PASSWORD_REUSED", "기존 비밀번호와 다른 비밀번호를 입력해 주세요.", Map.of("newPassword", "기존 비밀번호와 다르게 입력해 주세요."));
        }
        PasswordPolicyValidator.validate(newPassword, properties.getSecurity().getPasswordMinLength(), "newPassword");

        String newHash = passwordEncoder.encode(newPassword);
        userMapper.updatePassword(user.id(), newHash, false);
        EmployeeUser updated = userMapper.findById(user.id());
        EduUserPrincipal updatedPrincipal = loadPrincipal(updated);

        request.getSession(true);
        request.changeSessionId();
        persistPrincipal(updatedPrincipal, request, response);

        CsrfToken freshCsrf = csrfTokenRepository.generateToken(request);
        csrfTokenRepository.saveToken(freshCsrf, request, response);

        auditService.record(updatedPrincipal.getId(), updatedPrincipal.getLoginId(), "AUTH_PASSWORD_CHANGE", "USER", updatedPrincipal.getId().toString(), "SUCCESS", Map.of());
        return toMeResponse(updatedPrincipal);
    }

    public AuthMeResponse toMeResponse(EduUserPrincipal principal) {
        LocalDate businessDate = KoreanBusinessDate.today();
        return new AuthMeResponse(
                principal.getId().toString(),
                principal.getLoginId(),
                principal.getDisplayName(),
                principal.getRoles(),
                principal.getPermissions(),
                principal.isMustChangePassword(),
                businessDate.toString(),
                (short) businessDate.getYear(),
                KoreanBusinessDate.defaultSeasonCode(businessDate)
        );
    }

    private EduUserPrincipal loadPrincipal(EmployeeUser user) {
        List<String> roles = userMapper.findRoleCodesByUserId(user.id());
        List<String> permissions = userMapper.findPermissionsByUserId(user.id());
        return new EduUserPrincipal(user, roles, permissions);
    }

    private void persistPrincipal(EduUserPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities()
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }

    private void recordFailure(String ipKey, EmployeeUser user, int maxAttempts, int lockMinutes, OffsetDateTime now, String loginId) {
        OffsetDateTime lockUntil = now.plusMinutes(lockMinutes);
        ipFailures.compute(ipKey, (k, prev) -> {
            if (prev == null || (prev.lockedUntil() != null && prev.lockedUntil().isBefore(now))) {
                return new IpFailureWindow(1, maxAttempts <= 1 ? lockUntil : null);
            }
            int nextCount = prev.count() + 1;
            return new IpFailureWindow(nextCount, nextCount >= maxAttempts ? lockUntil : prev.lockedUntil());
        });

        if (user != null) {
            userMapper.recordFailedLogin(user.id(), maxAttempts, lockUntil);
            auditService.record(user.id(), loginId, "AUTH_LOGIN", "USER", user.id().toString(), "FAILURE", Map.of("active", user.active()));
        } else {
            auditService.record(null, loginId, "AUTH_LOGIN", "USER", loginId, "FAILURE", Map.of("reason", "NOT_FOUND"));
        }
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private record IpFailureWindow(int count, OffsetDateTime lockedUntil) {
    }

    public record AuthMeResponse(
            String userId,
            String loginId,
            String displayName,
            Set<String> roles,
            Set<String> permissions,
            boolean mustChangePassword,
            String businessDate,
            short businessYear,
            String seasonCode
    ) {
    }
}
