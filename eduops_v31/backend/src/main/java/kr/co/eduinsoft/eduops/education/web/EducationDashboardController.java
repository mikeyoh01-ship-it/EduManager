package kr.co.eduinsoft.eduops.education.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import kr.co.eduinsoft.eduops.education.domain.EducationFinanceSummary;
import kr.co.eduinsoft.eduops.education.service.CourseRunService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class EducationDashboardController {
    private final CourseRunService service;

    public EducationDashboardController(CourseRunService service) {
        this.service = service;
    }

    @GetMapping("/api/dashboard/settlement-delays")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public SettlementDelays settlementDelays(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season) {
        return new SettlementDelays(service.countSettlementDelays(actor, year, season));
    }

    public record SettlementDelays(long count) {}

    @GetMapping("/api/dashboard/education-finance")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public EducationFinanceSummary educationFinance(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season) {
        return service.dashboardFinance(actor, year, season);
    }

    @GetMapping("/api/dashboard/education-finance/seasons")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public List<EducationFinanceSummary.Period> educationFinanceComparison(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam @Min(2000) @Max(2200) int year) {
        return service.dashboardFinanceComparison(actor, year);
    }

    @GetMapping("/api/dashboard/education-finance/years")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public List<EducationFinanceSummary.Year> educationFinanceYears(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam @Min(2000) @Max(2200) int year) {
        return service.dashboardFinanceYears(actor, year);
    }
}
