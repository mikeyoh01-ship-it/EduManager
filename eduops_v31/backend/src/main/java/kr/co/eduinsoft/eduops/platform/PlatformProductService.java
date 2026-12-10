package kr.co.eduinsoft.eduops.platform;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.platform.mapper.PlatformProductMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Service
public class PlatformProductService {
    private final PlatformProductMapper mapper;
    private final AuditService audit;

    public PlatformProductService(PlatformProductMapper mapper, AuditService audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<PlatformProduct> list(String keyword, int page, int size) {
        String search = keyword.strip();
        int effectivePage = size == 0 ? 1 : page;
        long offset = (effectivePage - 1L) * size;
        return new ApiPageResponse<>(mapper.list(search, size == 0 ? 1000 : size, offset), mapper.count(search),
                Map.of(), Map.of(), effectivePage, size, OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID create(EduUserPrincipal actor, UUID key, PlatformProduct.Create request) {
        String name = request.name().strip();
        var prior = mapper.findCreation(actor.getId(), key);
        if (prior != null) return replay(prior, name);
        UUID id = UUID.randomUUID();
        if (mapper.insert(id, name, actor.getId(), key) == 0) {
            prior = mapper.findCreation(actor.getId(), key);
            if (prior != null) return replay(prior, name);
            throw duplicate();
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_PRODUCT_CREATE", "PLATFORM_PRODUCT",
                id.toString(), "SUCCESS", Map.of());
        return id;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void update(EduUserPrincipal actor, UUID id, PlatformProduct.Update request) {
        int changed;
        try {
            changed = mapper.update(id, request.name().strip(), request.active(), request.version(), actor.getId());
        } catch (DuplicateKeyException e) {
            throw duplicate();
        }
        if (changed == 0) {
            if (!mapper.exists(id)) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "PLATFORM_PRODUCT_NOT_FOUND", "플랫폼 상품을 찾을 수 없습니다.");
            }
            throw new BusinessException(HttpStatus.CONFLICT, "PLATFORM_PRODUCT_STALE", "다른 사용자가 상품을 변경했습니다. 목록을 새로 불러오세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_PRODUCT_UPDATE", "PLATFORM_PRODUCT",
                id.toString(), "SUCCESS", Map.of("active", request.active(), "version", request.version() + 1));
    }

    private static UUID replay(PlatformProduct.Creation prior, String name) {
        if (prior.name().equals(name)) return prior.id();
        throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 상품 등록에 사용한 요청입니다.");
    }

    private static BusinessException duplicate() {
        return new BusinessException(HttpStatus.CONFLICT, "PLATFORM_PRODUCT_DUPLICATE", "같은 이름의 상품이 이미 있습니다.");
    }
}
