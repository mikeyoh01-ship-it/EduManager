package kr.co.eduinsoft.eduops.books;

import com.fasterxml.jackson.annotation.JsonFormat;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.BookPaymentController.Allocation;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import kr.co.eduinsoft.eduops.books.mapper.BookPaymentMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BookPaymentService {
    private final BookPaymentMapper mapper;
    private final BookOrderMapper orders;
    private final AuditService audit;

    public BookPaymentService(BookPaymentMapper mapper, BookOrderMapper orders, AuditService audit) {
        this.mapper = mapper;
        this.orders = orders;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public History history(EduUserPrincipal actor, UUID orderId) {
        var order = requireOrder(actor, orderId, false);
        var candidates = actor.hasPermission("BOOK_ORDER", "UPDATE")
                ? mapper.candidates(order.organizationId()) : List.<Candidate>of();
        return new History(mapper.history(orderId), candidates);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID register(EduUserPrincipal actor, UUID key, BookPaymentController.Payment request) {
        return record(actor, key, null, request.amount(), request.paidAt(), request.allocations());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID allocate(EduUserPrincipal actor, UUID paymentId, UUID key, BookPaymentController.Allocations request) {
        return record(actor, key, paymentId, null, null, request.allocations());
    }

    private UUID record(EduUserPrincipal actor, UUID key, UUID paymentId, BigDecimal amount, OffsetDateTime paidAt,
            List<Allocation> allocations) {
        requireFinance(actor);
        var sorted = allocations.stream().sorted(Comparator.comparing(Allocation::orderId)).toList();
        if (sorted.stream().map(Allocation::orderId).distinct().count() != sorted.size()) {
            throw conflict("BOOK_PAYMENT_DUPLICATE_ORDER", "같은 주문은 한 번만 선택할 수 있습니다.");
        }
        String fingerprint = key == null ? null : fingerprint(paymentId, amount, paidAt, sorted);
        if (key != null) {
            UUID prior = replay(actor, key, fingerprint);
            if (prior != null) return prior;
        }

        boolean creating = paymentId == null;
        UUID id = creating ? UUID.randomUUID() : paymentId;
        UUID organization;
        BigDecimal available;
        if (creating) {
            organization = requireOrder(actor, sorted.getFirst().orderId(), true).organizationId();
            available = amount;
        } else {
            mapper.lock("book-payment:" + id);
            var payment = requirePayment(actor, id);
            if (!payment.allocatable()) throw conflict("BOOK_PAYMENT_NOT_CONFIRMED", "확정된 결제만 추가 배분할 수 있습니다.");
            organization = payment.organizationId();
            available = payment.amount().subtract(mapper.usedPayment(id));
        }
        BigDecimal requested = sorted.stream().map(Allocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (requested.compareTo(available) > 0) {
            throw conflict("BOOK_PAYMENT_AMOUNT_EXCEEDED", "배분액 합계가 결제 잔액을 초과합니다.");
        }

        if (creating) {
            mapper.insertPayment(id, amount, paidAt);
            mapper.insertBookPayment(id, organization);
        }
        // All writers acquire the same order row locks in UUID order. Returns use the same order lock.
        for (var allocation : sorted) {
            UUID orderId = allocation.orderId();
            var order = requireOrder(actor, orderId, true);
            if (!organization.equals(order.organizationId()) || !"CONFIRMED".equals(order.status())) {
                throw conflict("BOOK_PAYMENT_ORDER_INELIGIBLE", "같은 기관의 확정 주문만 배분할 수 있습니다.");
            }
            var filter = new BookOrderMapper.Filter(actor.getId(), global(actor), null, "", null, null, orderId, null, null);
            BigDecimal netCost = orders.sumNetBookCost(filter);
            BigDecimal existingPayable = mapper.payableAmount(orderId);
            BigDecimal limit = existingPayable == null ? netCost : netCost.min(existingPayable);
            if (allocation.amount().compareTo(limit.subtract(mapper.usedOrder(orderId))) > 0) {
                throw conflict("BOOK_PAYMENT_ORDER_EXCEEDED", "배분액이 주문의 미배분 순교재비를 초과합니다.");
            }
            mapper.ensurePayable(orderId, netCost);
            if (mapper.insertAllocation(id, orderId, allocation.amount()) == 0) {
                throw conflict("BOOK_PAYMENT_ALREADY_ALLOCATED", "이 결제에서 이미 배분한 주문입니다.");
            }
        }
        if (key != null) mapper.insertRequest(actor.getId(), key, id, fingerprint);
        audit.record(actor.getId(), actor.getLoginId(), creating ? "BOOK_PAYMENT_CREATE" : "BOOK_PAYMENT_ALLOCATE",
                "BOOK_PAYMENT", id.toString(), "SUCCESS", Map.of("orderCount", sorted.size()));
        return id;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID reverse(EduUserPrincipal actor, UUID paymentId, UUID key, BookPaymentController.Reversal request) {
        requireFinance(actor);
        String reason = request.reason().strip();
        var replacement = request.replacement();
        String replacementHash = replacement == null ? "" : fingerprint(null, replacement.amount(),
                replacement.paidAt(), replacement.allocations().stream().sorted(Comparator.comparing(Allocation::orderId)).toList());
        String fingerprint = hash("reversal|" + paymentId + "|" + replacementHash + "|" + reason);
        UUID replay = replay(actor, key, fingerprint);
        if (replay != null) return replay;

        mapper.lock("book-payment:" + paymentId);
        var payment = requirePayment(actor, paymentId);
        if (!payment.allocatable()) {
            throw conflict("BOOK_PAYMENT_NOT_CONFIRMED", "이미 취소됐거나 취소할 수 없는 결제입니다.");
        }
        var affected = new java.util.TreeSet<>(mapper.allocatedOrders(paymentId));
        if (replacement != null) {
            replacement.allocations().forEach(allocation -> affected.add(allocation.orderId()));
        }
        for (UUID orderId : affected) {
            if (!requireOrder(actor, orderId, true).organizationId().equals(payment.organizationId())) {
                throw conflict("BOOK_PAYMENT_ORDER_INELIGIBLE", "같은 기관의 주문만 정정할 수 있습니다.");
            }
        }

        UUID reversalId = UUID.randomUUID();
        mapper.insertReversalPayment(reversalId, paymentId, payment.amount());
        UUID replacementId = replacement == null ? null : record(actor, null, null, replacement.amount(),
                replacement.paidAt(), replacement.allocations());
        mapper.insertReversal(paymentId, reversalId, replacementId, reason, actor.getId());
        mapper.insertRequest(actor.getId(), key, paymentId, fingerprint);
        audit.record(actor.getId(), actor.getLoginId(), replacement == null ? "BOOK_PAYMENT_REVERSE" : "BOOK_PAYMENT_CORRECT",
                "BOOK_PAYMENT", paymentId.toString(), "SUCCESS", Map.of("reversalId", reversalId.toString()));
        return paymentId;
    }

    private UUID replay(EduUserPrincipal actor, UUID key, String fingerprint) {
        mapper.lock("book-payment-request:" + actor.getId() + ":" + key);
        var prior = mapper.findRequest(actor.getId(), key);
        if (prior == null) return null;
        requirePayment(actor, prior.id());
        if (prior.fingerprint().equals(fingerprint)) return prior.id();
        throw conflict("IDEMPOTENCY_KEY_REUSED", "이미 다른 교재 결제 요청에 사용한 키입니다.");
    }

    private Payment requirePayment(EduUserPrincipal actor, UUID paymentId) {
        var payment = mapper.findPayment(paymentId, actor.getId(), global(actor));
        if (payment != null) return payment;
        throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_PAYMENT_NOT_FOUND", "접근 가능한 교재 결제를 찾을 수 없습니다.");
    }

    private static void requireFinance(EduUserPrincipal actor) {
        if (!actor.hasPermission("BOOK_ORDER", "READ_FINANCE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "BOOK_PAYMENT_FINANCE_REQUIRED", "교재 재무 조회 권한이 필요합니다.");
        }
    }

    private Order requireOrder(EduUserPrincipal actor, UUID id, boolean lock) {
        var order = mapper.findOrder(id, actor.getId(), global(actor), lock);
        if (order != null) return order;
        throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_NOT_FOUND", "접근 가능한 주문을 찾을 수 없습니다.");
    }

    private static boolean global(EduUserPrincipal actor) {
        return actor.hasRole("ADMIN") || actor.hasRole("SUPER_ADMIN");
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }

    private static String fingerprint(UUID payment, BigDecimal amount, OffsetDateTime paidAt, List<Allocation> allocations) {
        var data = new StringBuilder();
        if (payment == null) {
            data.append(amount.toPlainString()).append('|').append(paidAt.toInstant());
        } else {
            data.append(payment);
        }
        for (var allocation : allocations) {
            data.append('|').append(allocation.orderId()).append(':').append(allocation.amount().toPlainString());
        }
        return hash(data.toString());
    }

    private static String hash(String data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(data.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record History(List<Entry> entries, List<Candidate> candidates) { }
    public record Candidate(UUID id, String label) { }
    public record Order(UUID organizationId, String status) { }
    public record SavedRequest(UUID id, String fingerprint) { }
    public record Payment(UUID organizationId, BigDecimal amount, boolean allocatable) { }
    public record Entry(UUID id, OffsetDateTime paidAt, boolean allocatable,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal allocated,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal remaining,
            OffsetDateTime reversedAt, String reversalReason, UUID replacementPaymentId) { }
}
