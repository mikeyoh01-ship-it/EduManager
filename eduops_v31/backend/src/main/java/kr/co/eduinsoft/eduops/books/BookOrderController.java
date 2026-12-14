package kr.co.eduinsoft.eduops.books;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/book-orders")
public class BookOrderController {
    private final BookOrderMapper mapper;
    private final BookOrderCreationService creation;
    private final BookOrderUpdateService updates;

    private final GridCsvService csv;

    public BookOrderController(BookOrderMapper mapper, BookOrderCreationService creation, BookOrderUpdateService updates, GridCsvService csv) {
        this.csv = csv;
        this.mapper = mapper;
        this.creation = creation;
        this.updates = updates;
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "BOOK_ORDER", action = "UPDATE")
    public void update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody BookOrderUpdateService.Request request) {
        updates.update(actor, id, request);
    }

    @GetMapping("/options")
    @RequirePermission(resource = "BOOK_ORDER", action = "CREATE")
    public BookOrderCreationService.Options options(@AuthenticationPrincipal EduUserPrincipal actor) {
        return creation.options(actor);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "BOOK_ORDER", action = "CREATE")
    public BookOrderCreationService.Created create(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody BookOrderCreationService.Request request) {
        return creation.create(actor, key, request);
    }

    @GetMapping("/export")
    @RequirePermission(resource = "BOOK_ORDER", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer orderYear,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(actor, GridReport.BOOK_ORDER, organizationId == null ? null : "ORGANIZATION_HISTORY",
                columns, response, (page, size) -> list(actor, year, orderYear, keyword, page, size, organizationId));
    }

    @GetMapping
    @RequirePermission(resource = "BOOK_ORDER", action = "READ")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<BookOrderRow> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer orderYear,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(0) @Max(100) int size,
            @RequestParam(required = false) UUID organizationId) {
        if (organizationId != null && !actor.hasPermission("ORGANIZATION_HISTORY", "READ")) {
            throw new AccessDeniedException("Missing permission ORGANIZATION_HISTORY:READ");
        }
        LocalDate orderedFrom = orderYear == null ? null : LocalDate.of(orderYear, 1, 1);
        LocalDate orderedBefore = orderedFrom == null ? null : orderedFrom.plusYears(1);
        var filter = new BookOrderMapper.Filter(actor.getId(),
                actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN"), year, keyword.trim(),
                orderedFrom, orderedBefore, null, null, organizationId);
        int effectivePage = size == 0 ? 1 : page;
        long offset = (effectivePage - 1L) * size;
        boolean readFinance = actor.hasPermission("BOOK_ORDER", "READ_FINANCE");
        var rows = mapper.findPage(filter, readFinance, size, offset);
        long totalCount = mapper.count(filter);
        Map<String, Object> totals = readFinance
                ? Map.of("netBookCost", mapper.sumNetBookCost(filter).toPlainString()) : Map.of();
        return new ApiPageResponse<>(rows, totalCount, totals, Map.of(),
                effectivePage, size, OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }
}
