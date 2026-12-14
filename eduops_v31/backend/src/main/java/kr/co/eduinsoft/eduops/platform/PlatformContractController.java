package kr.co.eduinsoft.eduops.platform;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.platform.mapper.PlatformContractMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;

@RestController
@RequestMapping("/api/platform-contracts")
public class PlatformContractController {
    private final PlatformContractMapper mapper;

    private final PlatformContractService writes;

    private final GridCsvService csv;

    public PlatformContractController(PlatformContractMapper mapper, PlatformContractService writes, GridCsvService csv) {
        this.csv = csv;
        this.mapper = mapper;
        this.writes = writes;
    }

    @GetMapping("/{id}")
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "READ")
    public PlatformContractWrite.Detail detail(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id) {
        return writes.detail(actor, id);
    }

    @GetMapping("/options")
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "READ")
    public PlatformContractWrite.Options options(@AuthenticationPrincipal EduUserPrincipal actor) {
        return writes.options(actor);
    }

    @GetMapping("/options/owners")
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "READ")
    public List<PlatformContractWrite.Option> owners(@AuthenticationPrincipal EduUserPrincipal actor, @RequestParam UUID organizationId) {
        return writes.owners(actor, organizationId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "CREATE")
    public Map<String, UUID> create(@AuthenticationPrincipal EduUserPrincipal actor, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody PlatformContractWrite.Fields request) {
        return Map.of("id", writes.create(actor, key, request));
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "UPDATE")
    public void update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody PlatformContractWrite.Update request) {
        writes.update(actor, id, request);
    }

    @GetMapping("/export")
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(actor, GridReport.PLATFORM_CONTRACT, organizationId == null ? null : "ORGANIZATION_HISTORY",
                columns, response, (page, size) -> list(actor, year, keyword, page, size, organizationId));
    }

    @GetMapping
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "READ")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<PlatformContractSummary> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(0) @Max(100) int size,
            @RequestParam(required = false) UUID organizationId) {
        if (organizationId != null && !actor.hasPermission("ORGANIZATION_HISTORY", "READ")) {
            throw new AccessDeniedException("Missing permission ORGANIZATION_HISTORY:READ");
        }
        var filter = PlatformContractMapper.Filter.forActor(actor, year, keyword.trim(), organizationId);
        boolean readFinance = actor.hasPermission("PLATFORM_CONTRACT", "READ_FINANCE");
        int effectivePage = size == 0 ? 1 : page;
        long offset = (effectivePage - 1L) * size;
        var now = OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE);
        var rows = mapper.findPage(filter, readFinance, actor.hasPermission("TASK", "READ"), now.toLocalDate(), size, offset);
        Map<String, Object> totals = new LinkedHashMap<>();
        Map<String, Long> missing = Map.of();
        if (readFinance) {
            var summary = mapper.summarizeRevenue(filter, null);
            totals.put("revenue", summary.revenue());
            missing = Map.of("revenue", summary.missingRevenueCount());
        }
        return new ApiPageResponse<>(rows, mapper.count(filter), totals, missing,
                effectivePage, size, now);
    }
}
