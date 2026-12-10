package kr.co.eduinsoft.eduops.security.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/roles")
public class AdminRoleController {

    private final AdminRoleService adminRoleService;

    public AdminRoleController(AdminRoleService adminRoleService) {
        this.adminRoleService = adminRoleService;
    }

    @GetMapping
    @RequirePermission(resource = "ADMIN_ROLE", action = "READ")
    public AdminRoleService.RolesOverviewResponse overview() {
        return adminRoleService.getRolesOverview();
    }

    @PutMapping("/{code}/permissions")
    @RequirePermission(resource = "ADMIN_ROLE", action = "UPDATE")
    public Map<String, Object> updatePermissions(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable String code,
            @Valid @RequestBody UpdateRolePermissionsRequest request
    ) {
        List<String> updated = adminRoleService.updateRolePermissions(actor, code, request.permissions());
        return Map.of("roleCode", code, "permissions", updated);
    }

    public record UpdateRolePermissionsRequest(@NotNull List<String> permissions) {
    }
}
