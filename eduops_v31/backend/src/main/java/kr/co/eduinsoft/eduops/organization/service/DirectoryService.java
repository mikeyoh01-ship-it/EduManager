package kr.co.eduinsoft.eduops.organization.service;

import jakarta.validation.constraints.*;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.organization.mapper.DirectoryMapper;
import kr.co.eduinsoft.eduops.organization.mapper.OrganizationMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DirectoryService {
    public record Department(UUID id, String name, boolean active, long version) {}
    public record Contact(UUID id, UUID departmentId, String name, String phone, String email, boolean active, long version) {
        @Override public String toString() { return "Contact[REDACTED]"; }
    }
    public record Directory(boolean active, List<Department> departments, List<Contact> contacts) {}
    public record DepartmentInput(@NotBlank @Size(max=120) String name, @NotNull Boolean active,
                                  @PositiveOrZero Long version) {}
    public record ContactInput(UUID departmentId, @NotBlank @Size(max=100) String name,
            @Size(max=50) @Pattern(regexp="[0-9+(). #xX-]*") String phone, @Email @Size(max=254) String email,
            @NotNull Boolean active, @PositiveOrZero Long version) {
        @Override public String toString() { return "ContactInput[REDACTED]"; }
    }

    private final OrganizationMapper organizations;
    private final DirectoryMapper mapper;
    private final AuditService audit;

    public DirectoryService(OrganizationMapper organizations, DirectoryMapper mapper, AuditService audit) {
        this.organizations = organizations;
        this.mapper = mapper;
        this.audit = audit;
    }

    private boolean access(EduUserPrincipal actor, UUID org, boolean write) {
        if (!actor.hasPermission("ORGANIZATION_HISTORY", "READ") || !actor.hasPermission("ORGANIZATION", "READ_CONTACT"))
            throw new AccessDeniedException("Missing directory access");
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        Boolean active = organizations.directoryAccess(org, actor.getId(), global, write);
        if (active == null) throw new BusinessException(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "기관을 찾을 수 없습니다.");
        if (write && !active) throw conflict("ORGANIZATION_INACTIVE", "사용 중지된 기관의 정보는 수정할 수 없습니다.");
        return active;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Directory list(EduUserPrincipal actor, UUID org) {
        boolean active = access(actor, org, false);
        var rows = mapper.contacts(org);
        audit.record(actor.getId(), actor.getLoginId(), "ORGANIZATION_CONTACT_READ", "ORGANIZATION", org.toString(),
                "SUCCESS", Map.of("count", rows.size()));
        return new Directory(active, mapper.departments(org), rows);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void saveDepartment(EduUserPrincipal actor, UUID org, UUID id, DepartmentInput input) {
        access(actor, org, true);
        boolean create = input.version() == null;
        var next = new Department(id, clean(input.name()), input.active(), create ? 0 : input.version());
        var current = mapper.departments(org).stream().filter(d -> d.id().equals(id)).findFirst().orElse(null);
        if (create && next.equals(current)) return;
        validateVersion(create, next.active(), next.version(), current == null ? null : current.version());
        if (mapper.duplicateName(org, id, next.name()))
            throw conflict("DUPLICATE_DEPARTMENT", "중지된 부서를 포함해 같은 이름의 부서가 있습니다.");
        if (!next.active() && mapper.hasActiveContacts(org, id))
            throw conflict("DEPARTMENT_IN_USE", "활성 담당자를 다른 부서로 옮기거나 사용 중지한 뒤 다시 시도하세요.");
        int count = create ? mapper.addDepartment(org, next, actor.getId()) : mapper.editDepartment(org, next, actor.getId());
        record(actor, org, id, "ORGANIZATION_DEPARTMENT", input.version(), next.active(), count);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void saveContact(EduUserPrincipal actor, UUID org, UUID id, ContactInput input) {
        access(actor, org, true);
        boolean create = input.version() == null;
        var next = new Contact(id, input.departmentId(), clean(input.name()), clean(input.phone()), clean(input.email()),
                input.active(), create ? 0 : input.version());
        var current = mapper.contact(org, id);
        if (create && next.equals(current)) return;
        validateVersion(create, next.active(), next.version(), current == null ? null : current.version());
        if (next.departmentId() != null && mapper.departments(org).stream().noneMatch(d ->
                d.id().equals(next.departmentId()) && (d.active() || (!next.active() && current != null
                        && d.id().equals(current.departmentId())))))
            throw conflict("INVALID_DEPARTMENT", "이 기관의 활성 부서를 선택하세요.");
        int count = create ? mapper.addContact(org, next, actor.getId()) : mapper.editContact(org, next, actor.getId());
        record(actor, org, id, "ORGANIZATION_CONTACT", input.version(), next.active(), count);
    }

    private static void validateVersion(boolean create, boolean active, long version, Long current) {
        if (create ? !active || current != null : current == null || current != version) throw stale();
    }

    private void record(EduUserPrincipal actor, UUID org, UUID id, String type, Long version, boolean active, int count) {
        if (count != 1) throw stale();
        audit.record(actor.getId(), actor.getLoginId(), type + (version == null ? "_CREATE" : "_UPDATE"), type,
                id.toString(), "SUCCESS", Map.of("organizationId", org.toString(),
                        "version", version == null ? 0L : version + 1, "active", active));
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.chars().anyMatch(Character::isISOControl))
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_CONTACT", "입력값을 확인하세요.");
        return value.strip();
    }

    private static BusinessException stale() {
        return conflict("DIRECTORY_STALE", "다른 사용자가 정보를 변경했습니다. 목록을 다시 조회하세요.");
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }
}
