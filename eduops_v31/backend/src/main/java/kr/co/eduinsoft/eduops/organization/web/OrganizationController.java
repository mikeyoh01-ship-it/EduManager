package kr.co.eduinsoft.eduops.organization.web;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.organization.domain.OrganizationSummary;
import kr.co.eduinsoft.eduops.organization.service.OrganizationService;
import kr.co.eduinsoft.eduops.organization.service.OrganizationService.OrganizationAliases;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {

    private final OrganizationService service;

    private final GridCsvService csv;

    public OrganizationController(OrganizationService service, GridCsvService csv) {
        this.csv = csv;
        this.service = service;
    }

    @GetMapping("/export")
    @RequirePermission(resource = "ORGANIZATION_HISTORY", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal principal,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "name,asc") String sort,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(principal, GridReport.ORGANIZATION_HISTORY, null,
                columns, response, (page, size) -> list(principal, keyword, active, page, size, sort));
    }

    @GetMapping
    @RequirePermission(resource = "ORGANIZATION_HISTORY", action = "READ")
    public ApiPageResponse<OrganizationSummary> list(
            @AuthenticationPrincipal EduUserPrincipal principal,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "name,asc") String sort) {
        return service.search(principal, keyword, active, page, size, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "ORGANIZATION", action = "CREATE")
    public OrganizationSummary create(@AuthenticationPrincipal EduUserPrincipal principal,
                                      @RequestHeader(value = "Idempotency-Key", defaultValue = "") String key,
                                      @Valid @RequestBody CreateRequest request) {
        UUID parsedKey;
        try {
            parsedKey = UUID.fromString(key);
            if (!parsedKey.toString().equalsIgnoreCase(key)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key 헤더에 UUID를 입력해 주세요.");
        }
        return service.create(principal, parsedKey, request.name());
    }

    @PatchMapping("/{id}")
    @RequirePermission(resource = "ORGANIZATION", action = "UPDATE")
    public OrganizationSummary update(@AuthenticationPrincipal EduUserPrincipal principal,
                                      @PathVariable UUID id,
                                      @Valid @RequestBody UpdateRequest request) {
        return service.update(principal, id, request.name(), request.active(), request.version());
    }

    public record CreateRequest(@NotBlank @Size(max = 200) String name) {
    }

    @GetMapping("/{id}/aliases")
    @RequirePermission(resource = "ORGANIZATION_HISTORY", action = "READ")
    public OrganizationAliases getAliases(@AuthenticationPrincipal EduUserPrincipal principal, @PathVariable UUID id) {
        return service.getAliases(principal, id);
    }

    @PatchMapping("/{id}/aliases")
    @RequirePermission(resource = "ORGANIZATION", action = "UPDATE")
    public OrganizationAliases updateAliases(@AuthenticationPrincipal EduUserPrincipal principal, @PathVariable UUID id,
                                             @Valid @RequestBody UpdateAliasesRequest request) {
        return service.updateAliases(principal, id, request.version(), request.aliases());
    }

    public record UpdateAliasesRequest(@NotNull @PositiveOrZero Long version,
                                       @NotNull @Size(max = 100) List<@NotBlank @Size(max = 200) String> aliases) {
    }

    public record UpdateRequest(@NotBlank @Size(max = 200) String name, @NotNull Boolean active,
                                @NotNull @PositiveOrZero Long version) {
    }
}
