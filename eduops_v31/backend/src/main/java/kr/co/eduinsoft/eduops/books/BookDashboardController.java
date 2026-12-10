package kr.co.eduinsoft.eduops.books;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BookDashboardController {
    private final BookOrderMapper mapper;

    public BookDashboardController(BookOrderMapper mapper) {
        this.mapper = mapper;
    }

    @GetMapping("/api/dashboard/book-cost")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public BookCostSummary bookCost(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season) {
        if (!actor.hasPermission("DASHBOARD", "READ_FINANCE") || !actor.hasPermission("BOOK_ORDER", "READ")
                || !actor.hasPermission("BOOK_ORDER", "READ_FINANCE")) {
            throw new AccessDeniedException("Missing dashboard or book order finance permission");
        }
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        return mapper.summarizeBookCost(new BookOrderMapper.Filter(actor.getId(), global, year, "", null, null, null, season, null));
    }
}
