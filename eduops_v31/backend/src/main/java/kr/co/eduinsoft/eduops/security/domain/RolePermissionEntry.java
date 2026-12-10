package kr.co.eduinsoft.eduops.security.domain;

public record RolePermissionEntry(
        String roleCode,
        String resource,
        String action
) {
}
