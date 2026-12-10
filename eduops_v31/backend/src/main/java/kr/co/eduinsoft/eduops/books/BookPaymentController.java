package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class BookPaymentController {
    private final BookPaymentService service;

    public BookPaymentController(BookPaymentService service) {
        this.service = service;
    }

    @GetMapping("/book-orders/{orderId}/payments")
    @RequirePermission(resource = "BOOK_ORDER", action = "READ_FINANCE")
    public BookPaymentService.History history(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID orderId) {
        return service.history(actor, orderId);
    }

    @PostMapping("/book-payments")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public Map<String, UUID> register(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Payment request) {
        return Map.of("paymentId", service.register(actor, key, request));
    }

    @PostMapping("/payments/{paymentId}/allocations")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public Map<String, UUID> allocate(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID paymentId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Allocations request) {
        return Map.of("paymentId", service.allocate(actor, paymentId, key, request));
    }

    @PostMapping("/book-payments/{paymentId}/reversals")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public Map<String, UUID> reverse(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID paymentId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Reversal request) {
        return Map.of("paymentId", service.reverse(actor, paymentId, key, request));
    }

    public record Reversal(@NotBlank @Size(max = 300) String reason, @Valid Payment replacement) { }

    public record Payment(@NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount,
            @NotNull OffsetDateTime paidAt, @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid Allocation> allocations) { }

    public record Allocations(@NotNull @Size(min = 1, max = 50) List<@NotNull @Valid Allocation> allocations) { }

    public record Allocation(@NotNull UUID orderId,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount) { }
}
