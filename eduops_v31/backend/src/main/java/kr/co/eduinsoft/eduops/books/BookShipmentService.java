package kr.co.eduinsoft.eduops.books;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookShipmentMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.http.HttpStatus;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class BookShipmentService {
    private final BookShipmentMapper mapper;
    private final AuditService audit;

    public BookShipmentService(BookShipmentMapper mapper, AuditService audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Shipment> list(EduUserPrincipal actor, UUID orderId) {
        var scope = scope(actor, orderId);
        assertAccessible(scope);
        return mapper.findShipments(scope);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Shipment create(EduUserPrincipal actor, UUID orderId, UUID key, BookShipmentController.Request request) {
        var scope = scope(actor, orderId);
        String status = assertAccessible(scope);
        var shipment = new Shipment(UUID.randomUUID(), request.shippedAt().truncatedTo(ChronoUnit.MICROS),
                blankToNull(request.method()), blankToNull(request.trackingNumber()), "SHIPPED");
        var prior = mapper.findCreation(scope, key);
        if (prior != null) return replay(prior, shipment);
        if (!"CONFIRMED".equals(status)) throw notConfirmed();
        if (mapper.insertShipment(scope, key, shipment) == 0) {
            prior = mapper.findCreation(scope, key);
            if (prior != null) return replay(prior, shipment);
            throw notConfirmed();
        }
        audit.record(actor.getId(), actor.getLoginId(), "BOOK_ORDER_SHIPMENT_CREATE", "BOOK_ORDER",
                orderId.toString(), "SUCCESS", Map.of("shipmentId", shipment.id().toString()));
        return shipment;
    }

    private String assertAccessible(BookShipmentMapper.Scope scope) {
        String status = mapper.findOrderStatus(scope);
        if (status != null) return status;
        throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_NOT_FOUND", "접근 가능한 주문을 찾을 수 없습니다.");
    }

    private static Shipment replay(Shipment prior, Shipment requested) {
        if (Objects.equals(prior.shippedAt(), requested.shippedAt())
                && Objects.equals(prior.method(), requested.method())
                && Objects.equals(prior.trackingNumber(), requested.trackingNumber())) return prior;
        throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 출고 등록에 사용한 요청입니다.");
    }

    private static BusinessException notConfirmed() {
        return new BusinessException(HttpStatus.CONFLICT, "BOOK_ORDER_NOT_CONFIRMED", "확정된 주문에 출고를 등록할 수 있습니다.");
    }

    private static BookShipmentMapper.Scope scope(EduUserPrincipal actor, UUID orderId) {
        return new BookShipmentMapper.Scope(orderId, actor.getId(), actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record Shipment(UUID id, LocalDateTime shippedAt, String method, String trackingNumber, String status) { }
}
