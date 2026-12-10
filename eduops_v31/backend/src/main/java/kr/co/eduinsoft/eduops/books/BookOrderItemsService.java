package kr.co.eduinsoft.eduops.books;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BookOrderItemsService {
    private final BookOrderMapper mapper;
    private final AuditService audit;

    public BookOrderItemsService(BookOrderMapper mapper, AuditService audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Editor editor(EduUserPrincipal actor, UUID orderId) {
        var order = requireDraft(actor, orderId);
        return new Editor(order.version(), mapper.activeDraftItems(orderId), mapper.books());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(EduUserPrincipal actor, UUID orderId, Request request) {
        var order = requireDraft(actor, orderId);
        if (order.version() != request.version()
                || mapper.bumpDraftVersion(orderId, actor.getId(), global(actor), request.version()) == 0) {
            throw BookOrderUpdateService.staleOrder();
        }

        var current = mapper.activeDraftItems(orderId).stream().collect(Collectors.toMap(Item::id, Function.identity()));
        var retained = new HashSet<UUID>();
        var additions = new ArrayList<BookOrderCreationService.Item>();
        for (var change : request.items()) {
            BookOrderCreationService.validateItemAmount(change.quantity(), change.unitPrice());
            if (change.id() == null) {
                if (change.bookId() == null) throw invalidItems();
                additions.add(new BookOrderCreationService.Item(change.bookId(), change.quantity(), change.unitPrice()));
                continue;
            }
            var existing = current.get(change.id());
            if (existing == null || !retained.add(change.id())
                    || (change.bookId() != null && !change.bookId().equals(existing.bookId()))) {
                throw invalidItems();
            }
            if (existing.quantity() != change.quantity() || existing.unitPrice().compareTo(change.unitPrice()) != 0) {
                if (mapper.updateDraftItem(orderId, change.id(), actor.getId(), change) == 0) throw protectedItem();
            }
        }
        for (UUID id : current.keySet()) {
            if (!retained.contains(id) && mapper.removeDraftItem(orderId, id, actor.getId()) == 0) throw protectedItem();
        }
        if (!additions.isEmpty() && mapper.insertItems(orderId, additions) != additions.size()) throw invalidItems();

        audit.record(actor.getId(), actor.getLoginId(), "BOOK_ORDER_ITEMS_UPDATE", "BOOK_ORDER", orderId.toString(),
                "SUCCESS", Map.of("itemCount", request.items().size(), "version", order.version() + 1));
    }

    private BookOrderUpdateService.DraftState requireDraft(EduUserPrincipal actor, UUID orderId) {
        if (!actor.hasPermission("BOOK_ORDER", "READ_FINANCE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "BOOK_ORDER_ITEM_FINANCE_REQUIRED", "품목 수정에는 교재 재무 조회 권한이 필요합니다.");
        }
        var order = mapper.findDraftState(orderId, actor.getId(), global(actor));
        if (order == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "BOOK_ORDER_NOT_FOUND", "접근 가능한 주문을 찾을 수 없습니다.");
        }
        if (!"DRAFT".equals(order.status())) throw BookOrderUpdateService.staleOrder();
        return order;
    }

    private static boolean global(EduUserPrincipal actor) {
        return actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
    }

    private static BusinessException invalidItems() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BOOK_ORDER_ITEMS_INVALID",
                "주문 품목과 추가할 도서를 확인하세요. 도서를 바꾸려면 기존 품목을 제거하고 다시 추가하세요.");
    }

    private static BusinessException protectedItem() {
        return new BusinessException(HttpStatus.CONFLICT, "BOOK_ORDER_ITEM_PROTECTED", "반품이나 연결 이력이 있는 주문 품목은 변경할 수 없습니다.");
    }

    public record Request(@NotNull @PositiveOrZero Long version, @NotNull @Size(max = 100) List<@Valid @NotNull Change> items) { }
    public record Change(UUID id, UUID bookId, @NotNull @Positive Integer quantity,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal unitPrice) { }
    public record Item(UUID id, UUID bookId, String title, int quantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal unitPrice) { }
    public record Editor(long version, List<Item> items, List<BookOrderCreationService.Option> books) { }
}
