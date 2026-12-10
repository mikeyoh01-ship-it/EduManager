package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/book-orders/{orderId}/shipments")
public class BookShipmentController {
    private final BookShipmentService service;

    public BookShipmentController(BookShipmentService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "BOOK_ORDER", action = "READ")
    public List<BookShipmentService.Shipment> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID orderId) {
        return service.list(actor, orderId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public BookShipmentService.Shipment create(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID orderId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Request request) {
        return service.create(actor, orderId, key, request);
    }

    public record Request(@NotNull LocalDateTime shippedAt, @Size(max = 100) String method,
            @Size(max = 100) String trackingNumber) { }
}
