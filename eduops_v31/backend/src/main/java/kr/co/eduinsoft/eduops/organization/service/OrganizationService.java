package kr.co.eduinsoft.eduops.organization.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.organization.domain.OrganizationSummary;
import kr.co.eduinsoft.eduops.organization.mapper.OrganizationMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OrganizationService {

    private final OrganizationMapper mapper;
    private final EduOpsProperties properties;
    private final AuditService auditService;

    public OrganizationService(OrganizationMapper mapper, EduOpsProperties properties, AuditService auditService) {
        this.mapper = mapper;
        this.properties = properties;
        this.auditService = auditService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrganizationSummary create(EduUserPrincipal principal, UUID key, String name) {
        String normalizedName = name.strip();
        UUID id = UUID.randomUUID();
        if (mapper.insert(id, normalizedName, principal.getId(), key) == 0) {
            OrganizationSummary created = mapper.findCreation(principal.getId(), key);
            if (created == null || !created.name().equals(normalizedName)) {
                throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                        "이미 다른 등록 요청에 사용된 키입니다.");
            }
            return created;
        }
        if (!hasGlobalAccess(principal)) {
            mapper.assignScope(principal.getId(), id);
        }
        auditService.record(principal.getId(), principal.getLoginId(), "ORGANIZATION_CREATE", "ORGANIZATION",
                id.toString(), "SUCCESS", Map.of("version", 0));
        return new OrganizationSummary(id, normalizedName, true, 0);
    }

    @Transactional
    public OrganizationSummary update(EduUserPrincipal principal, UUID id, String name, boolean active, long version) {
        String normalizedName = name.strip();
        if (mapper.update(id, normalizedName, active, version, principal.getId(), hasGlobalAccess(principal)) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "ORGANIZATION_UPDATE_CONFLICT",
                    "기관을 수정할 수 없습니다. 목록을 새로고침해 주세요.");
        }
        long newVersion = version + 1;
        auditService.record(principal.getId(), principal.getLoginId(), "ORGANIZATION_UPDATE", "ORGANIZATION",
                id.toString(), "SUCCESS", Map.of("previousVersion", version, "version", newVersion, "active", active));
        return new OrganizationSummary(id, normalizedName, active, newVersion);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrganizationAliases getAliases(EduUserPrincipal principal, UUID id) {
        Long version = mapper.findVersion(id, principal.getId(), hasGlobalAccess(principal));
        if (version == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "기관을 찾을 수 없습니다.");
        }
        return new OrganizationAliases(version, mapper.findAliases(id));
    }

    @Transactional
    public OrganizationAliases updateAliases(EduUserPrincipal principal, UUID id, long version, List<String> aliases) {
        List<String> normalized = aliases.stream().map(String::strip).distinct().sorted().toList();
        if (normalized.size() != aliases.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "DUPLICATE_ORGANIZATION_ALIAS",
                    "같은 별칭을 두 번 입력할 수 없습니다.");
        }
        if (mapper.advanceVersion(id, version, principal.getId(), hasGlobalAccess(principal)) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "ORGANIZATION_UPDATE_CONFLICT",
                    "기관을 수정할 수 없습니다. 목록을 새로고침해 주세요.");
        }

        List<String> previous = mapper.findAliases(id);
        Set<String> desired = Set.copyOf(normalized);
        Set<String> existing = Set.copyOf(previous);
        List<String> removed = previous.stream().filter(alias -> !desired.contains(alias)).toList();
        List<String> added = normalized.stream().filter(alias -> !existing.contains(alias)).toList();
        if (!removed.isEmpty()) {
            mapper.deleteAliases(id, removed);
        }
        if (!added.isEmpty() && mapper.insertAliases(id, added) != added.size()) {
            throw new BusinessException(HttpStatus.CONFLICT, "ORGANIZATION_ALIAS_CONFLICT",
                    "다른 기관에서 사용 중인 별칭이 있습니다.");
        }
        long newVersion = version + 1;
        auditService.record(principal.getId(), principal.getLoginId(), "ORGANIZATION_ALIAS_UPDATE", "ORGANIZATION",
                id.toString(), "SUCCESS",
                Map.of("previousVersion", version, "version", newVersion, "added", added.size(), "removed", removed.size()));
        return new OrganizationAliases(newVersion, mapper.findAliases(id));
    }

    public record OrganizationAliases(long version, List<String> aliases) {
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<OrganizationSummary> search(
            EduUserPrincipal principal, String keyword, Boolean active, int page, int size, String sort) {
        boolean globalAccess = hasGlobalAccess(principal);
        String searchTerm = keyword.strip();
        int maxFullRows = properties.getGrid().getMaxFullRows();
        int limit = switch (size) {
            case 0 -> maxFullRows;
            case 20, 30, 50, 100 -> size;
            default -> 20;
        };
        int effectivePage = size == 0 ? 1 : Math.max(1, page);
        long offset = (long) (effectivePage - 1) * limit;

        long totalCount = mapper.count(principal.getId(), globalAccess, searchTerm, active);
        if (size == 0 && totalCount > maxFullRows) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "FULL_QUERY_LIMIT_EXCEEDED",
                    "전체 조회 상한(" + maxFullRows + "행)을 초과했습니다. 페이지를 나누어 조회해 주세요.");
        }

        List<OrganizationSummary> rows = mapper.findPage(
                principal.getId(), globalAccess, searchTerm, active, "name,desc".equals(sort), limit, offset);
        return new ApiPageResponse<>(rows, totalCount, Map.of(), Map.of(),
                effectivePage, size == 0 ? 0 : limit, OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    private boolean hasGlobalAccess(EduUserPrincipal principal) {
        return principal.hasRole("SUPER_ADMIN") || principal.hasRole("ADMIN");
    }
}
