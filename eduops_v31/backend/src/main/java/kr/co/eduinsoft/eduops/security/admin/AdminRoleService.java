package kr.co.eduinsoft.eduops.security.admin;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.domain.RoleDto;
import kr.co.eduinsoft.eduops.security.domain.RolePermissionEntry;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AdminRoleService {

    private static final Set<String> PROTECTED_SUPER_ADMIN_PERMISSIONS = Set.of(
            "ADMIN_USER:READ",
            "ADMIN_USER:MANAGE_SUPER_ADMIN",
            "ADMIN_ROLE:READ",
            "ADMIN_ROLE:UPDATE"
    );

    private static final List<PermissionCatalogItem> CATALOG = List.of(
            new PermissionCatalogItem("DASHBOARD", "READ", "대시보드 조회"),
            new PermissionCatalogItem("DASHBOARD", "READ_FINANCE", "대시보드 재무 조회"),
            new PermissionCatalogItem("COURSE_RUN", "READ", "교육현황 조회"),
            new PermissionCatalogItem("COURSE_RUN", "CREATE", "교육현황 등록"),
            new PermissionCatalogItem("COURSE_RUN", "UPDATE", "교육현황 수정"),
            new PermissionCatalogItem("COURSE_RUN", "DELETE", "교육현황 삭제"),
            new PermissionCatalogItem("COURSE_RUN", "DOWNLOAD", "교육현황 출력/CSV"),
            new PermissionCatalogItem("COURSE_RUN", "READ_FINANCE", "교육현황 금액 조회"),
            new PermissionCatalogItem("COURSE_RUN", "SETTLE", "교육 정산 변경"),
            new PermissionCatalogItem("COURSE_RUN", "APPROVE", "교육 마감 승인"),
            new PermissionCatalogItem("BOOK_ORDER", "READ", "교재현황 조회"),
            new PermissionCatalogItem("BOOK_ORDER", "MANAGE_CATALOG", "도서·공급처 기준정보 관리"),
            new PermissionCatalogItem("BOOK_ORDER", "CREATE", "교재현황 등록"),
            new PermissionCatalogItem("BOOK_ORDER", "UPDATE", "교재현황 수정"),
            new PermissionCatalogItem("BOOK_ORDER", "DELETE", "교재현황 삭제"),
            new PermissionCatalogItem("BOOK_ORDER", "DOWNLOAD", "교재현황 출력/CSV"),
            new PermissionCatalogItem("BOOK_ORDER", "READ_FINANCE", "교재 금액 조회"),
            new PermissionCatalogItem("INSTRUCTOR", "READ", "강사현황 조회"),
            new PermissionCatalogItem("INSTRUCTOR", "CREATE", "강사 등록"),
            new PermissionCatalogItem("INSTRUCTOR", "UPDATE", "강사 수정"),
            new PermissionCatalogItem("INSTRUCTOR", "DELETE", "강사 삭제"),
            new PermissionCatalogItem("INSTRUCTOR", "DOWNLOAD", "강사현황 출력/CSV"),
            new PermissionCatalogItem("INSTRUCTOR", "READ_CONTACT", "강사 연락처 조회"),
            new PermissionCatalogItem("INSTRUCTOR", "MANAGE_PAYEE", "강사 지급대상 연결 관리"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "READ", "플랫폼 도입 조회"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "CREATE", "플랫폼 계약 등록"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "UPDATE", "플랫폼 계약 수정"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "DELETE", "플랫폼 계약 삭제"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "DOWNLOAD", "플랫폼 출력/CSV"),
            new PermissionCatalogItem("PLATFORM_CONTRACT", "READ_FINANCE", "플랫폼 금액 조회"),
            new PermissionCatalogItem("PLATFORM_PRODUCT", "READ", "플랫폼 상품 조회"),
            new PermissionCatalogItem("PLATFORM_PRODUCT", "CREATE", "플랫폼 상품 등록"),
            new PermissionCatalogItem("PLATFORM_PRODUCT", "UPDATE", "플랫폼 상품 수정"),
            new PermissionCatalogItem("PLATFORM_BILLING", "CREATE", "플랫폼 청구·입금 등록"),
            new PermissionCatalogItem("PLATFORM_BILLING", "UPDATE", "플랫폼 청구·입금 취소·정정"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "READ", "강사료 지급 조회"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "CREATE", "지급 요청 등록"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "UPDATE", "지급 내역 수정"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "SUBMIT", "강사료 지급요청 제출"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "REVIEW", "지급 검토"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "APPROVE", "지급 승인"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "CONFIRM_TRANSFER", "이체 확인"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "REVERSE", "지급 정정/취소"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "RECORD_TAX", "강사료 세금 신고·납부 기록"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "DOWNLOAD", "지급내역 출력/CSV"),
            new PermissionCatalogItem("INSTRUCTOR_PAYMENT", "READ_FINANCE", "지급 금액 조회"),
            new PermissionCatalogItem("PAYEE_SECURE", "WRITE", "지급대상 민감정보 암호화 저장"),
            new PermissionCatalogItem("PAYEE_SECURE", "REVEAL", "민감정보 재인증 복호화"),
            new PermissionCatalogItem("PAYEE_SECURE", "LINK", "강사료 지급계좌 버전 연결"),
            new PermissionCatalogItem("PAYEE_SECURE_SCOPE", "MANAGE", "지급대상별 민감정보 접근 범위 관리"),
            new PermissionCatalogItem("TASK", "READ", "업무 체크리스트 조회"),
            new PermissionCatalogItem("TASK", "UPDATE", "업무 체크리스트 수정"),
            new PermissionCatalogItem("TASK", "DOWNLOAD", "체크리스트 출력/CSV"),
            new PermissionCatalogItem("ORGANIZATION_HISTORY", "READ", "기관별 이력 조회"),
            new PermissionCatalogItem("ORGANIZATION_HISTORY", "DOWNLOAD", "기관별 이력 출력/CSV"),
            new PermissionCatalogItem("ORGANIZATION", "CREATE", "기관 등록"),
            new PermissionCatalogItem("ORGANIZATION", "UPDATE", "기관 수정"),
            new PermissionCatalogItem("ORGANIZATION", "READ_CONTACT", "기관 부서·담당자 조회"),
            new PermissionCatalogItem("ORGANIZATION", "MANAGE_CONTACT", "기관 부서·담당자 관리"),
            new PermissionCatalogItem("COURSE_MASTER", "READ", "과정관리 조회"),
            new PermissionCatalogItem("COURSE_MASTER", "CREATE", "과정 등록"),
            new PermissionCatalogItem("COURSE_MASTER", "UPDATE", "과정 개정"),
            new PermissionCatalogItem("COURSE_MASTER", "DEACTIVATE", "과정 사용중지"),
            new PermissionCatalogItem("COURSE_MASTER", "DOWNLOAD", "과정 출력/CSV"),
            new PermissionCatalogItem("EXCEL_IMPORT", "READ", "엑셀 업로드 이력 조회"),
            new PermissionCatalogItem("EXCEL_IMPORT", "EXECUTE", "엑셀 일괄 업로드 실행"),
            new PermissionCatalogItem("ADMIN_USER", "READ", "직원 목록 조회"),
            new PermissionCatalogItem("ADMIN_USER", "CREATE", "직원 등록"),
            new PermissionCatalogItem("ADMIN_USER", "UPDATE", "직원 수정/비밀번호 초기화"),
            new PermissionCatalogItem("ADMIN_USER", "DEACTIVATE", "직원 사용중지"),
            new PermissionCatalogItem("ADMIN_USER", "MANAGE_SUPER_ADMIN", "슈퍼관리자 관리"),
            new PermissionCatalogItem("ADMIN_ROLE", "READ", "역할 및 권한 조회"),
            new PermissionCatalogItem("ADMIN_ROLE", "UPDATE", "역할 권한 변경"),
            new PermissionCatalogItem("AUDIT", "READ", "감사 이력 조회"),
            new PermissionCatalogItem("AUDIT", "DOWNLOAD", "감사 이력 출력/CSV"),
            new PermissionCatalogItem("ATTACHMENT", "READ", "증빙 조회"),
            new PermissionCatalogItem("ATTACHMENT", "CREATE", "증빙 업로드"),
            new PermissionCatalogItem("ATTACHMENT", "DOWNLOAD", "증빙 다운로드"),
            new PermissionCatalogItem("PREFERENCE", "READ", "목록 설정 조회"),
            new PermissionCatalogItem("PREFERENCE", "UPDATE", "목록 설정 저장")
    );

    private static final Set<String> VALID_PERMISSIONS = CATALOG.stream()
            .map(c -> c.resource() + ":" + c.action())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private final SecurityUserMapper userMapper;
    private final AuditService auditService;

    public AdminRoleService(SecurityUserMapper userMapper, AuditService auditService) {
        this.userMapper = userMapper;
        this.auditService = auditService;
    }

    public RolesOverviewResponse getRolesOverview() {
        List<RoleDto> roles = userMapper.findAllRoles();
        List<RolePermissionEntry> entries = userMapper.findAllRolePermissions();
        Map<String, List<String>> granted = new LinkedHashMap<>();
        for (RoleDto role : roles) {
            granted.put(role.code(), new ArrayList<>());
        }
        for (RolePermissionEntry entry : entries) {
            granted.computeIfAbsent(entry.roleCode(), k -> new ArrayList<>())
                    .add(entry.resource() + ":" + entry.action());
        }
        return new RolesOverviewResponse(roles, CATALOG, granted);
    }

    @Transactional
    public List<String> updateRolePermissions(EduUserPrincipal actor, String roleCode, List<String> permissions) {
        RoleDto role = userMapper.findRoleByCode(roleCode);
        if (role == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "존재하지 않는 역할입니다.");
        }
        List<String> normalized = permissions == null ? List.of() : permissions.stream().map(String::trim).distinct().toList();
        for (String perm : normalized) {
            if (!VALID_PERMISSIONS.contains(perm)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PERMISSION", "허용되지 않은 권한 키입니다: " + perm);
            }
        }
        if ("SUPER_ADMIN".equals(roleCode)) {
            for (String required : PROTECTED_SUPER_ADMIN_PERMISSIONS) {
                if (!normalized.contains(required)) {
                    throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PROTECTED_PERMISSION", "슈퍼관리자의 필수 관리 권한(" + required + ")은 제거할 수 없습니다.");
                }
            }
        }

        userMapper.deleteRolePermissions(roleCode);
        for (String perm : normalized) {
            int sep = perm.indexOf(':');
            userMapper.insertRolePermission(roleCode, perm.substring(0, sep), perm.substring(sep + 1));
        }
        userMapper.incrementAuthVersionForRole(roleCode);

        auditService.record(
                actor.getId(),
                actor.getLoginId(),
                "ADMIN_ROLE_PERMISSIONS_UPDATE",
                "ROLE",
                roleCode,
                "SUCCESS",
                Map.of("permissionCount", normalized.size())
        );
        return normalized;
    }

    public record PermissionCatalogItem(String resource, String action, String label) {
    }

    public record RolesOverviewResponse(
            List<RoleDto> roles,
            List<PermissionCatalogItem> catalog,
            Map<String, List<String>> rolePermissions
    ) {
    }
}
