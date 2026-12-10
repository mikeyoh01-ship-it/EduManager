package kr.co.eduinsoft.eduops.security.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.domain.AdminUserDto;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    @RequirePermission(resource = "ADMIN_USER", action = "READ")
    public ApiPageResponse<AdminUserDto> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort
    ) {
        return adminUserService.listUsers(keyword, active, role, page, size, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "ADMIN_USER", action = "CREATE")
    public AdminUserDto create(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @Valid @RequestBody CreateUserRequest request
    ) {
        return adminUserService.createUser(actor, request.loginId(), request.displayName(), request.initialPassword(), request.roles());
    }

    @PatchMapping("/{id}")
    @RequirePermission(resource = "ADMIN_USER", action = "UPDATE")
    public AdminUserDto update(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id,
            @RequestBody UpdateUserRequest request
    ) {
        return adminUserService.updateUser(actor, id, request.displayName(), request.active(), request.roles());
    }

    @PostMapping("/{id}/deactivate")
    @RequirePermission(resource = "ADMIN_USER", action = "DEACTIVATE")
    public AdminUserDto deactivate(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id
    ) {
        return adminUserService.deactivateUser(actor, id);
    }

    @PostMapping("/{id}/reset-password")
    @RequirePermission(resource = "ADMIN_USER", action = "UPDATE")
    public Map<String, Object> resetPassword(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id,
            @Valid @RequestBody ResetPasswordRequest request
    ) {
        adminUserService.resetPassword(actor, id, request.temporaryPassword());
        return Map.of("reset", true);
    }

    public record CreateUserRequest(
            @NotBlank(message = "아이디를 입력해 주세요.") String loginId,
            @NotBlank(message = "이름을 입력해 주세요.") String displayName,
            @NotBlank(message = "초기 비밀번호를 입력해 주세요.") String initialPassword,
            @NotEmpty(message = "최소 1개 이상의 역할을 선택해 주세요.") List<String> roles
    ) {
    }

    public record UpdateUserRequest(
            String displayName,
            Boolean active,
            List<String> roles
    ) {
    }

    public record ResetPasswordRequest(
            @NotBlank(message = "임시 비밀번호를 입력해 주세요.") String temporaryPassword
    ) {
    }
}
