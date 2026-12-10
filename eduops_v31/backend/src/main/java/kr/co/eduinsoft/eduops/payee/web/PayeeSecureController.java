package kr.co.eduinsoft.eduops.payee.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRevision;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureReveal;
import kr.co.eduinsoft.eduops.payee.service.PayeeSecureService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/payees/{payeeId}/secure-info")
@ConditionalOnProperty(prefix = "eduops.payee.secure", name = "enabled", havingValue = "true")
public class PayeeSecureController {

    private final PayeeSecureService service;
    private final AuditService auditService;

    public PayeeSecureController(PayeeSecureService service, AuditService auditService) {
        this.service = service;
        this.auditService = auditService;
    }

    @PutMapping("/{secureRecordId}")
    @RequirePermission(resource = "PAYEE_SECURE", action = "WRITE")
    public PayeeSecureRevision saveAccount(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID payeeId,
            @PathVariable UUID secureRecordId,
            @Valid @RequestBody SaveAccountRequest request
    ) {
        try {
            return service.saveAccount(actor, payeeId, secureRecordId, request.accountNumber(), request.accountHolder(),
                    request.bankName(), request.reasonCode());
        } catch (OpenBaoTransitClient.OpenBaoUnavailableException ex) {
            auditService.record(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_WRITE", "PAYEE_SECURE",
                    payeeId.toString(), "FAILURE",
                    Map.of("payeeId", payeeId.toString(), "reasonCode", request.reasonCode(), "reason", "CRYPTO_UNAVAILABLE"));
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "CRYPTO_UNAVAILABLE",
                    "민감정보 암호화 서비스를 사용할 수 없습니다.");
        }
    }

    @PostMapping("/{secureRecordId}/reveal")
    @RequirePermission(resource = "PAYEE_SECURE", action = "REVEAL")
    public PayeeSecureReveal revealAccount(
            @AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID payeeId,
            @PathVariable UUID secureRecordId,
            @Valid @RequestBody RevealRequest request
    ) {
        return service.revealAccount(actor, payeeId, secureRecordId, request.currentPassword(), request.reasonCode());
    }

    public record SaveAccountRequest(
            @NotBlank @Size(max = 64) @Pattern(regexp = "[0-9 -]+") String accountNumber,
            @NotBlank @Size(max = 100) String accountHolder,
            @NotBlank @Size(max = 100) String bankName,
            @NotBlank @Pattern(regexp = "PAYMENT_PREPARATION|PAYMENT_CORRECTION|SETTLEMENT_RECONCILIATION") String reasonCode
    ) { }

    public record RevealRequest(
            @NotBlank @Size(max = 1024) String currentPassword,
            @NotBlank @Pattern(regexp = "PAYMENT_PREPARATION|PAYMENT_CORRECTION|SETTLEMENT_RECONCILIATION") String reasonCode
    ) { }
}
