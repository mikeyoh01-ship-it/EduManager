package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/book-orders/{orderId}/returns")
public class BookReturnController {
    private final BookReturnService service;

    public BookReturnController(BookReturnService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "BOOK_ORDER", action = "READ")
    public List<BookReturnService.Entry> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID orderId) {
        return service.list(actor, orderId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public BookReturnService.Entry create(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID orderId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Request request) {
        return service.create(actor, orderId, key, request);
    }

    public record Request(@NotNull UUID itemId, @NotNull @Positive Integer quantity,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal refundAmount,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal returnFee) { }
}
