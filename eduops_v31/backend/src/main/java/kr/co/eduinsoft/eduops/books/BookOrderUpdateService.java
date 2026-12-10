package kr.co.eduinsoft.eduops.books;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@Service
public class BookOrderUpdateService {
    private final BookOrderMapper mapper;
    private final AuditService audit;

    public BookOrderUpdateService(BookOrderMapper mapper, AuditService audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional
    public void update(EduUserPrincipal actor, UUID orderId, Request request) {
        UUID actorId = actor.getId();
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        var current = mapper.findDraftState(orderId, actorId, global);
        if (current == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_NOT_FOUND", "접근 가능한 주문을 찾을 수 없습니다.");
        }
        if (!"DRAFT".equals(current.status()) || current.version() != request.version()) {
            throw staleOrder();
        }
        if (request.status() == Status.CONFIRMED
                && (request.orderDate() == null || !current.hasSupplier() || !current.hasItems())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BOOK_ORDER_CONFIRMATION_INCOMPLETE",
                    "확정하려면 주문일, 공급처와 주문 품목이 필요합니다.");
        }
        int updated = mapper.updateDraft(orderId, actorId, global, request);
        if (updated == 0) throw staleOrder();
        audit.record(actorId, actor.getLoginId(), "BOOK_ORDER_UPDATE", "BOOK_ORDER", orderId.toString(), "SUCCESS",
                Map.of("previousStatus", current.status(), "status", request.status().name(), "version", current.version() + 1));
    }

    static BusinessException staleOrder() {
        return new BusinessException(HttpStatus.CONFLICT, "BOOK_ORDER_STALE",
                "주문이 변경되었습니다. 목록을 새로 불러온 뒤 확인하세요.");
    }

    public enum Status { DRAFT, CONFIRMED, CANCELLED }

    public record Request(@NotNull @PositiveOrZero Long version, @NotNull Status status,
            LocalDate orderDate, @Size(max = 2000) String note) { }
    public record DraftState(String status, long version, boolean hasSupplier, boolean hasItems) { }
}
