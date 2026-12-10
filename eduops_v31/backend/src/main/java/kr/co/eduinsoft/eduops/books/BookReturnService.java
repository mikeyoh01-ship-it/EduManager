package kr.co.eduinsoft.eduops.books;

import com.fasterxml.jackson.annotation.JsonFormat;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookReturnMapper;
import kr.co.eduinsoft.eduops.books.mapper.BookShipmentMapper;
import kr.co.eduinsoft.eduops.books.mapper.BookShipmentMapper.Scope;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BookReturnService {
    private final BookReturnMapper mapper;
    private final BookShipmentMapper orders;
    private final AuditService audit;

    public BookReturnService(BookReturnMapper mapper, BookShipmentMapper orders, AuditService audit) {
        this.mapper = mapper;
        this.orders = orders;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Entry> list(EduUserPrincipal actor, UUID orderId) {
        var scope = scope(actor, orderId);
        requireOrder(orders.findOrderStatus(scope));
        return mapper.findReturns(scope, canReadFinance(actor));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Entry create(EduUserPrincipal actor, UUID orderId, UUID key, BookReturnController.Request request) {
        if (!canReadFinance(actor)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "BOOK_RETURN_FINANCE_REQUIRED", "반품 등록에는 교재 재무 조회 권한이 필요합니다.");
        }

        var scope = scope(actor, orderId);
        // Lock before reading prior requests or summing returns so concurrent inserts see committed rows.
        String status = mapper.lockOrder(scope);
        requireOrder(status);
        var prior = mapper.findCreation(scope, key);
        if (prior != null) {
            if (prior.itemId().equals(request.itemId()) && prior.quantity() == request.quantity()
                    && prior.refundAmount().compareTo(request.refundAmount()) == 0
                    && prior.returnFee().compareTo(request.returnFee()) == 0) {
                return prior;
            }
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 반품 등록에 사용한 요청입니다.");
        }
        if (!"CONFIRMED".equals(status)) {
            throw new BusinessException(HttpStatus.CONFLICT, "BOOK_ORDER_NOT_CONFIRMED", "확정된 주문에 반품을 등록할 수 있습니다.");
        }
        if (!mapper.containsItem(orderId, request.itemId())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_ITEM_NOT_FOUND", "주문에서 해당 품목을 찾을 수 없습니다.");
        }

        UUID id = UUID.randomUUID();
        if (mapper.insertReturn(scope, key, id, request) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "BOOK_RETURN_QUANTITY_EXCEEDED", "누적 반품 수량이 주문 수량을 초과합니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "BOOK_ORDER_RETURN_CREATE", "BOOK_ORDER",
                orderId.toString(), "SUCCESS", Map.of("returnId", id.toString()));
        return mapper.findCreation(scope, key);
    }

    private static void requireOrder(String status) {
        if (status == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_NOT_FOUND", "접근 가능한 주문을 찾을 수 없습니다.");
        }
    }

    private static boolean canReadFinance(EduUserPrincipal actor) {
        return actor.hasPermission("BOOK_ORDER", "READ_FINANCE");
    }

    private static Scope scope(EduUserPrincipal actor, UUID orderId) {
        return new Scope(orderId, actor.getId(), actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN"));
    }

    public record Entry(UUID id, UUID itemId, String title, int quantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal refundAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal returnFee, String status, LocalDateTime createdAt) { }
}
