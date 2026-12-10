package kr.co.eduinsoft.eduops.platform;

import jakarta.validation.Valid;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/platform-contracts/{contractId}/billing")
public class PlatformBillingController {
    private final PlatformBillingService service;

    public PlatformBillingController(PlatformBillingService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "PLATFORM_CONTRACT", action = "READ_FINANCE")
    public PlatformBilling.Ledger ledger(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId) {
        return service.ledger(actor, contractId);
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_BILLING", action = "CREATE")
    public Map<String, UUID> invoice(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PlatformBilling.InvoiceRequest request) {
        return Map.of("id", service.registerInvoice(actor, contractId, key, request));
    }

    @PostMapping("/invoices/{invoiceId}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_BILLING", action = "CREATE")
    public Map<String, UUID> receipt(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId,
            @PathVariable UUID invoiceId, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody PlatformBilling.ReceiptRequest request) {
        return Map.of("id", service.registerReceipt(actor, contractId, invoiceId, key, request));
    }

    @PostMapping("/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_BILLING", action = "CREATE")
    public Map<String, UUID> batchReceipt(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PlatformBilling.BatchReceiptRequest request) {
        return Map.of("id", service.registerBatch(actor, contractId, key, request));
    }

    @PostMapping("/invoices/{invoiceId}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_BILLING", action = "UPDATE")
    public Map<String, UUID> adjustInvoice(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId,
            @PathVariable UUID invoiceId, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody PlatformBilling.InvoiceAdjustment request) {
        return Map.of("id", service.adjustInvoice(actor, contractId, invoiceId, key, request));
    }

    @PostMapping("/receipts/{receiptId}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "PLATFORM_BILLING", action = "UPDATE")
    public Map<String, UUID> adjustReceipt(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID contractId,
            @PathVariable UUID receiptId, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody PlatformBilling.ReceiptAdjustment request) {
        return Map.of("id", service.adjustReceipt(actor, contractId, receiptId, key, request));
    }
}
