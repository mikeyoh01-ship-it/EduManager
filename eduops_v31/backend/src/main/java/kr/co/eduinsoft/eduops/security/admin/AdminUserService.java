package kr.co.eduinsoft.eduops.security.admin;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.common.util.SortAllowlist;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.auth.PasswordPolicyValidator;
import kr.co.eduinsoft.eduops.security.domain.AdminUserDto;
import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.domain.RoleDto;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AdminUserService {

    private static final String SUPER_ADMIN_ROLE = "SUPER_ADMIN";

    private static final Map<String, String> SORT_ALLOWLIST = Map.of(
            "createdAt,desc", "u.created_at DESC, u.login_id ASC",
            "createdAt,asc", "u.created_at ASC, u.login_id ASC",
            "loginId,asc", "u.login_id ASC",
            "loginId,desc", "u.login_id DESC",
            "displayName,asc", "u.display_name ASC, u.login_id ASC",
            "displayName,desc", "u.display_name DESC, u.login_id ASC",
            "lastLoginAt,desc", "u.last_login_at DESC NULLS LAST, u.login_id ASC"
    );

    private final SecurityUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final EduOpsProperties properties;

    public AdminUserService(
            SecurityUserMapper userMapper,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            EduOpsProperties properties
    ) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.properties = properties;
    }

    public ApiPageResponse<AdminUserDto> listUsers(String keyword, Boolean active, String roleCode, int page, int size, String sort) {
        int normalizedPage = Math.max(1, page);
        int maxFull = properties.getGrid().getMaxFullRows();
        int effectiveSize = resolvePageSize(size, maxFull);
        String orderBy = SortAllowlist.resolve(sort, SORT_ALLOWLIST, "u.created_at DESC, u.login_id ASC");

        long totalCount = userMapper.countUsers(keyword, active, roleCode);
        if (size == 0 && totalCount > maxFull) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "FULL_QUERY_LIMIT_EXCEEDED", "전체 조회 상한(" + maxFull + "행)을 초과했습니다.");
        }
        int offset = (normalizedPage - 1) * effectiveSize;
        List<EmployeeUser> users = userMapper.findUsersPage(keyword, active, roleCode, orderBy, offset, effectiveSize);
        List<AdminUserDto> rows = users.stream()
                .map(u -> toDto(u, userMapper.findRoleCodesByUserId(u.id())))
                .toList();

        long activeUsers = userMapper.countUsers(keyword, true, roleCode);
        return new ApiPageResponse<>(
                rows,
                totalCount,
                Map.of("totalUsers", totalCount, "activeUsers", activeUsers),
                Map.of(),
                normalizedPage,
                size == 0 ? 0 : effectiveSize,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE)
        );
    }

    @Transactional
    public AdminUserDto createUser(EduUserPrincipal actor, String rawLoginId, String rawDisplayName, String rawPassword, List<String> roles) {
        String loginId = rawLoginId == null ? "" : rawLoginId.trim();
        String displayName = rawDisplayName == null ? "" : rawDisplayName.trim();
        if (loginId.isEmpty() || displayName.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "아이디와 이름을 입력해 주세요.");
        }
        List<String> normalizedRoles = validateRoles(roles);
        if (normalizedRoles.contains(SUPER_ADMIN_ROLE) && !actor.hasPermission("ADMIN_USER", "MANAGE_SUPER_ADMIN")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "SUPER_ADMIN_MANAGE_FORBIDDEN", "슈퍼관리자 계정을 생성하거나 부여할 권한이 없습니다.");
        }
        if (userMapper.findByLoginId(loginId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "DUPLICATE_LOGIN_ID", "이미 등록된 아이디입니다.", Map.of("loginId", "이미 사용 중인 아이디입니다."));
        }
        PasswordPolicyValidator.validate(rawPassword, properties.getSecurity().getPasswordMinLength(), "initialPassword");

        UUID userId = UUID.randomUUID();
        String hash = passwordEncoder.encode(rawPassword);
        userMapper.insertUser(userId, loginId, displayName, hash, true, true);
        for (String roleCode : normalizedRoles) {
            userMapper.insertUserRole(userId, roleCode);
        }

        auditService.record(
                actor.getId(),
                actor.getLoginId(),
                "ADMIN_USER_CREATE",
                "USER",
                userId.toString(),
                "SUCCESS",
                Map.of("targetLoginId", loginId, "roles", normalizedRoles)
        );
        return toDto(userMapper.findById(userId), normalizedRoles);
    }

    @Transactional
    public AdminUserDto updateUser(EduUserPrincipal actor, UUID targetId, String rawDisplayName, Boolean active, List<String> roles) {
        EmployeeUser existing = userMapper.findById(targetId);
        if (existing == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "직원을 찾을 수 없습니다.");
        }
        List<String> currentRoles = userMapper.findRoleCodesByUserId(targetId);
        List<String> nextRoles = roles == null ? currentRoles : validateRoles(roles);
        boolean nextActive = active == null ? existing.active() : active;
        String nextDisplayName = rawDisplayName == null || rawDisplayName.isBlank() ? existing.displayName() : rawDisplayName.trim();

        boolean involvesSuperAdmin = currentRoles.contains(SUPER_ADMIN_ROLE) || nextRoles.contains(SUPER_ADMIN_ROLE);
        if (involvesSuperAdmin && !actor.hasPermission("ADMIN_USER", "MANAGE_SUPER_ADMIN")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "SUPER_ADMIN_MANAGE_FORBIDDEN", "슈퍼관리자 계정 또는 권한을 변경할 수 없습니다.");
        }

        boolean wasActiveSuperAdmin = existing.active() && currentRoles.contains(SUPER_ADMIN_ROLE);
        boolean remainsActiveSuperAdmin = nextActive && nextRoles.contains(SUPER_ADMIN_ROLE);
        if (wasActiveSuperAdmin && !remainsActiveSuperAdmin) {
            long activeSuperAdmins = userMapper.countActiveUsersWithRole(SUPER_ADMIN_ROLE);
            if (activeSuperAdmins <= 1) {
                throw new BusinessException(HttpStatus.CONFLICT, "LAST_SUPER_ADMIN_PROTECTED", "마지막 활성 슈퍼관리자는 비활성화하거나 권한을 해제할 수 없습니다.");
            }
        }

        boolean rolesChanged = !Set.copyOf(currentRoles).equals(Set.copyOf(nextRoles));
        boolean activeChanged = existing.active() != nextActive;
        boolean invalidateSessions = rolesChanged || activeChanged;

        userMapper.updateUser(targetId, nextDisplayName, nextActive, invalidateSessions);
        if (rolesChanged) {
            userMapper.deleteUserRoles(targetId);
            for (String roleCode : nextRoles) {
                userMapper.insertUserRole(targetId, roleCode);
            }
        }

        auditService.record(
                actor.getId(),
                actor.getLoginId(),
                "ADMIN_USER_UPDATE",
                "USER",
                targetId.toString(),
                "SUCCESS",
                Map.of("targetLoginId", existing.loginId(), "active", nextActive, "roles", nextRoles)
        );
        return toDto(userMapper.findById(targetId), nextRoles);
    }

    @Transactional
    public AdminUserDto deactivateUser(EduUserPrincipal actor, UUID targetId) {
        return updateUser(actor, targetId, null, false, null);
    }

    @Transactional
    public void resetPassword(EduUserPrincipal actor, UUID targetId, String temporaryPassword) {
        EmployeeUser existing = userMapper.findById(targetId);
        if (existing == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "직원을 찾을 수 없습니다.");
        }
        List<String> currentRoles = userMapper.findRoleCodesByUserId(targetId);
        if (currentRoles.contains(SUPER_ADMIN_ROLE) && !actor.hasPermission("ADMIN_USER", "MANAGE_SUPER_ADMIN")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "SUPER_ADMIN_MANAGE_FORBIDDEN", "슈퍼관리자 비밀번호를 초기화할 권한이 없습니다.");
        }
        PasswordPolicyValidator.validate(temporaryPassword, properties.getSecurity().getPasswordMinLength(), "temporaryPassword");
        userMapper.updatePassword(targetId, passwordEncoder.encode(temporaryPassword), true);
        auditService.record(
                actor.getId(),
                actor.getLoginId(),
                "ADMIN_USER_RESET_PASSWORD",
                "USER",
                targetId.toString(),
                "SUCCESS",
                Map.of("targetLoginId", existing.loginId())
        );
    }

    private List<String> validateRoles(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "ROLES_REQUIRED", "최소 1개 이상의 역할을 지정해야 합니다.", Map.of("roles", "역할을 선택해 주세요."));
        }
        Set<String> validCodes = new HashSet<>();
        for (RoleDto role : userMapper.findAllRoles()) {
            validCodes.add(role.code());
        }
        List<String> normalized = requested.stream().map(String::trim).distinct().toList();
        for (String code : normalized) {
            if (!validCodes.contains(code)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "존재하지 않는 역할 코드입니다: " + code);
            }
        }
        return normalized;
    }

    private static int resolvePageSize(int requestedSize, int maxFull) {
        if (requestedSize == 0) {
            return maxFull;
        }
        return switch (requestedSize) {
            case 20, 30, 50, 100 -> requestedSize;
            default -> 20;
        };
    }

    private static AdminUserDto toDto(EmployeeUser user, List<String> roles) {
        return new AdminUserDto(
                user.id(),
                user.loginId(),
                user.displayName(),
                user.active(),
                user.mustChangePassword(),
                user.authVersion(),
                user.failedLoginAttempts(),
                user.lockedUntil(),
                user.lastLoginAt(),
                user.createdAt(),
                roles
        );
    }
}
