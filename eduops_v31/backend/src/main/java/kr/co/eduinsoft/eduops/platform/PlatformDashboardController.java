package kr.co.eduinsoft.eduops.platform;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import kr.co.eduinsoft.eduops.platform.mapper.PlatformContractMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PlatformDashboardController {
    private final PlatformContractMapper mapper;

    public PlatformDashboardController(PlatformContractMapper mapper) {
        this.mapper = mapper;
    }

    @GetMapping("/api/dashboard/platform-revenue")
    @RequirePermission(resource = "DASHBOARD", action = "READ")
    public PlatformRevenueSummary revenue(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season) {
        if (!actor.hasPermission("DASHBOARD", "READ_FINANCE") || !actor.hasPermission("PLATFORM_CONTRACT", "READ")
                || !actor.hasPermission("PLATFORM_CONTRACT", "READ_FINANCE")) {
            throw new AccessDeniedException("Missing dashboard or platform finance permission");
        }
        return mapper.summarizeRevenue(PlatformContractMapper.Filter.forActor(actor, year, "", null), season);
    }
}
