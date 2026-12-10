package kr.co.eduinsoft.eduops.platform;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/platform-products")
public class PlatformProductController {
    private final PlatformProductService service;

    public PlatformProductController(PlatformProductService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "PLATFORM_PRODUCT", action = "READ")
    public ApiPageResponse<PlatformProduct> list(@RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(0) @Max(100) int size) {
        return service.list(keyword, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_PRODUCT", action = "CREATE")
    public Map<String, UUID> create(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PlatformProduct.Create request) {
        return Map.of("id", service.create(actor, key, request));
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "PLATFORM_PRODUCT", action = "UPDATE")
    public void update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody PlatformProduct.Update request) {
        service.update(actor, id, request);
    }
}
