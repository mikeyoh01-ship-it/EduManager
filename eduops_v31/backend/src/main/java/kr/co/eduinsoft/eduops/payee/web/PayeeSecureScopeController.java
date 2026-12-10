package kr.co.eduinsoft.eduops.payee.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureAccess;
import kr.co.eduinsoft.eduops.payee.service.PayeeSecureScopeService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/payees/{payeeId}/secure-access")
@ConditionalOnProperty(prefix = "eduops.payee.secure", name = "enabled", havingValue = "true")
public class PayeeSecureScopeController {
    private final PayeeSecureScopeService service;
    public PayeeSecureScopeController(PayeeSecureScopeService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "PAYEE_SECURE_SCOPE", action = "MANAGE")
    public List<PayeeSecureAccess> list(@PathVariable UUID payeeId) { return service.list(payeeId); }

    @PutMapping("/{userId}")
    @RequirePermission(resource = "PAYEE_SECURE_SCOPE", action = "MANAGE")
    public List<PayeeSecureAccess> replace(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID payeeId, @PathVariable UUID userId, @Valid @RequestBody ReplaceRequest request) {
        return service.replace(actor, payeeId, userId, request.actions());
    }

    public record ReplaceRequest(@NotNull List<@NotNull String> actions) { }
}
