package kr.co.eduinsoft.eduops.platform;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.platform.PlatformContractWrite.*;
import kr.co.eduinsoft.eduops.platform.mapper.PlatformContractMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class PlatformContractService {
    private final PlatformContractMapper mapper;
    private final AuditService audit;
    private final ObjectMapper json;

    public PlatformContractService(PlatformContractMapper mapper, AuditService audit, ObjectMapper json) {
        this.mapper = mapper;
        this.audit = audit;
        this.json = json;
    }

    public Detail detail(EduUserPrincipal actor, UUID id) {
        return detail(filter(actor), id, actor.hasPermission("PLATFORM_CONTRACT", "READ_FINANCE"));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Options options(EduUserPrincipal actor) {
        requireWriter(actor);
        return new Options(mapper.organizations(filter(actor)), mapper.products(), mapper.years());
    }

    public List<Option> owners(EduUserPrincipal actor, UUID organizationId) {
        requireWriter(actor);
        return mapper.owners(filter(actor), organizationId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID create(EduUserPrincipal actor, UUID key, Fields request) {
        var filter = filter(actor);
        var fields = validate(actor, request);
        requireService(fields);
        String fingerprint = fingerprint(fields);
        var prior = mapper.findCreation(filter, key);
        if (prior != null) return replay(prior, fingerprint);

        lockActiveProduct(fields.productId());
        UUID id = UUID.randomUUID();
        if (mapper.insert(filter, id, key, fingerprint, fields) == 0) {
            prior = mapper.findCreation(filter, key);
            if (prior != null) return replay(prior, fingerprint);
            throw invalidReferences();
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_CONTRACT_CREATE", "PLATFORM_CONTRACT",
                id.toString(), "SUCCESS", Map.of());
        return id;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void update(EduUserPrincipal actor, UUID id, Update request) {
        var filter = filter(actor);
        var fields = validate(actor, request.contract());
        var current = detail(filter, id, false);
        if (current.version() != request.version()) throw stale();
        if (current.productId() != null || clean(current.serviceName()) != null) requireService(fields);
        if (!current.organizationId().equals(fields.organizationId())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLATFORM_CONTRACT_ORGANIZATION_IMMUTABLE",
                    "등록된 계약의 기관은 변경할 수 없습니다.");
        }

        if (!Objects.equals(fields.productId(), current.productId())) lockActiveProduct(fields.productId());
        if (mapper.update(filter, id, request.version(), fields) == 0) {
            if (detail(filter, id, false).version() != request.version()) throw stale();
            throw invalidReferences();
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_CONTRACT_UPDATE", "PLATFORM_CONTRACT",
                id.toString(), "SUCCESS", Map.of("version", request.version() + 1));
    }

    private void lockActiveProduct(UUID productId) {
        if (productId != null && !Boolean.TRUE.equals(mapper.lockActiveProduct(productId))) {
            throw invalidReferences();
        }
    }

    private Detail detail(PlatformContractMapper.Filter filter, UUID id, boolean finance) {
        var contract = mapper.findDetail(filter, id, finance);
        if (contract != null) return contract;
        throw new BusinessException(HttpStatus.NOT_FOUND, "PLATFORM_CONTRACT_NOT_FOUND", "접근 가능한 플랫폼 계약을 찾을 수 없습니다.");
    }

    private static Fields validate(EduUserPrincipal actor, Fields fields) {
        if (fields.finance() != null && !actor.hasPermission("PLATFORM_CONTRACT", "READ_FINANCE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PLATFORM_CONTRACT_FINANCE_REQUIRED", "재무 항목 수정 권한이 필요합니다.");
        }
        if (fields.startDate() != null && fields.endDate() != null && fields.endDate().isBefore(fields.startDate())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLATFORM_CONTRACT_INVALID_PERIOD", "종료일은 시작일 이후여야 합니다.");
        }
        String serviceName = clean(fields.serviceName());
        var requested = fields.finance();
        Finance finance = requested == null ? null : new Finance(requested.revenue(),
                clean(requested.settlementStatus()), clean(requested.invoiceStatus()));
        return new Fields(fields.organizationId(), fields.businessYear(), fields.productId(), serviceName,
                fields.startDate(), fields.endDate(), clean(fields.scopeNote()), clean(fields.status()),
                clean(fields.reportStatus()), fields.ownerId(), finance);
    }

    private static void requireService(Fields fields) {
        if (fields.productId() == null && fields.serviceName() == null) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLATFORM_CONTRACT_SERVICE_REQUIRED", "상품이나 서비스명을 입력하세요.");
        }
    }

    private static void requireWriter(EduUserPrincipal actor) {
        if (!actor.hasPermission("PLATFORM_CONTRACT", "CREATE") && !actor.hasPermission("PLATFORM_CONTRACT", "UPDATE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PLATFORM_CONTRACT_WRITE_REQUIRED", "계약 등록 또는 수정 권한이 필요합니다.");
        }
    }

    private static PlatformContractMapper.Filter filter(EduUserPrincipal actor) {
        return PlatformContractMapper.Filter.forActor(actor, null, "", null);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private String fingerprint(Fields fields) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(fields)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID replay(Creation prior, String fingerprint) {
        if (prior.fingerprint().equals(fingerprint)) return prior.id();
        throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 계약 등록에 사용한 요청입니다.");
    }

    private static BusinessException stale() {
        return new BusinessException(HttpStatus.CONFLICT, "PLATFORM_CONTRACT_STALE", "다른 사용자가 계약을 변경했습니다. 다시 열어 주세요.");
    }

    private static BusinessException invalidReferences() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLATFORM_CONTRACT_INVALID_REFERENCE",
                "선택한 기관, 연도, 상품 또는 담당자를 사용할 수 없습니다.");
    }
}
