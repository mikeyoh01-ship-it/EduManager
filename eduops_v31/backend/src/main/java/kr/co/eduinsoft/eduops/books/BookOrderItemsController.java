package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/book-orders/{orderId}/items")
public class BookOrderItemsController {
    private final BookOrderItemsService service;

    public BookOrderItemsController(BookOrderItemsService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public BookOrderItemsService.Editor editor(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID orderId) {
        return service.editor(actor, orderId);
    }

    @PatchMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public void save(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID orderId,
            @Valid @RequestBody BookOrderItemsService.Request request) {
        service.save(actor, orderId, request);
    }
}
