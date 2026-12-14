package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/book-catalog/{kind}")
public class BookCatalogController {
    private final BookCatalogService service;

    public BookCatalogController(BookCatalogService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "BOOK_ORDER", action = "MANAGE_CATALOG")
    public BookCatalogService.Page list(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable BookCatalogService.Kind kind, @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "1") int page, @RequestParam(required = false) Boolean active) {
        return service.list(actor, kind, keyword, page, active);
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "BOOK_ORDER", action = "MANAGE_CATALOG")
    public void save(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable BookCatalogService.Kind kind,
            @PathVariable UUID id, @Valid @RequestBody BookCatalogService.Change change) {
        service.save(actor, kind, id, change);
    }
}
