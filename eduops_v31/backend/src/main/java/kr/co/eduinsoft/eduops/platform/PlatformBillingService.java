package kr.co.eduinsoft.eduops.platform;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.*;
import kr.co.eduinsoft.eduops.platform.mapper.PlatformBillingMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.TreeSet;
import java.util.Map;
import java.util.UUID;

@Service
public class PlatformBillingService {
    private final PlatformBillingMapper mapper;
    private final PlatformContractService contracts;
    private final AuditService audit;
    private final ObjectMapper json;

    public PlatformBillingService(PlatformBillingMapper mapper, PlatformContractService contracts, AuditService audit, ObjectMapper json) {
        this.mapper = mapper;
        this.contracts = contracts;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Ledger ledger(EduUserPrincipal actor, UUID contractId) {
        var contract = requireContract(actor, contractId);
        var invoices = mapper.invoices(contractId);
        BigDecimal billed = BigDecimal.ZERO;
        BigDecimal received = BigDecimal.ZERO;
        for (var invoice : invoices) {
            if ("CONFIRMED".equals(invoice.status())) {
                billed = billed.add(invoice.amount());
                received = received.add(invoice.allocated());
            }
        }
        String serviceName = contract.serviceName() == null ? contract.productName() : contract.serviceName();
        return new Ledger(contract.organizationName(), serviceName, contract.revenue(), billed, received,
                billed.subtract(received), invoices, mapper.receipts(contractId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID registerInvoice(EduUserPrincipal actor, UUID contractId, UUID key, InvoiceRequest request) {
        requireContract(actor, contractId);
        var fields = normalizeInvoice(request);
        String fingerprint = fingerprint(fields);
        var prior = mapper.findInvoiceCreation(contractId, actor.getId(), key);
        if (prior != null) return replay(prior, fingerprint);

        UUID id = UUID.randomUUID();
        if (mapper.insertInvoice(contractId, id, actor.getId(), key, fingerprint, fields) == 0) {
            prior = mapper.findInvoiceCreation(contractId, actor.getId(), key);
            if (prior != null) return replay(prior, fingerprint);
            throw reused();
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_INVOICE_CREATE", "PLATFORM_CONTRACT",
                contractId.toString(), "SUCCESS", Map.of("invoiceId", id.toString()));
        return id;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID registerReceipt(EduUserPrincipal actor, UUID contractId, UUID invoiceId, UUID key, ReceiptRequest request) {
        requireContract(actor, contractId);
        requireInvoice(contractId, invoiceId);
        mapper.lockInvoice(invoiceId);
        var fields = new ReceiptRequest(clean(request.referenceNo()),
                request.receivedAt().withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS), request.amount());
        String fingerprint = fingerprint(fields);
        var prior = mapper.findReceiptCreation(invoiceId, actor.getId(), key);
        if (prior != null) return replay(prior, fingerprint);

        requireCapacity(requireInvoice(contractId, invoiceId), fields.amount());
        UUID id = UUID.randomUUID();
        if (mapper.insertReceipt(id, actor.getId(), key, fingerprint, fields) == 0) {
            prior = mapper.findReceiptCreation(invoiceId, actor.getId(), key);
            if (prior != null) return replay(prior, fingerprint);
            throw new BusinessException(HttpStatus.CONFLICT, "PLATFORM_RECEIPT_DUPLICATE", "이미 사용된 입금 참조번호 또는 등록 키입니다.");
        }
        mapper.insertAllocation(id, invoiceId, fields.amount());
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_RECEIPT_CREATE", "PLATFORM_CONTRACT",
                contractId.toString(), "SUCCESS", Map.of("receiptId", id.toString(), "invoiceId", invoiceId.toString()));
        return id;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID registerBatch(EduUserPrincipal actor, UUID contractId, UUID key, BatchReceiptRequest request) {
        requireContract(actor, contractId);
        var fields = normalizeBatch(request);
        String hash = fingerprint(fields);
        lockInvoices(contractId, fields.allocations().stream().map(Allocation::invoiceId).toList());
        var prior = mapper.findBatchReceiptCreation(contractId, actor.getId(), key);
        if (prior != null) return replay(prior, hash);
        return storeBatch(actor, contractId, key, hash, fields);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID adjustInvoice(EduUserPrincipal actor, UUID contractId, UUID invoiceId, UUID key, InvoiceAdjustment request) {
        requireContract(actor, contractId);
        requireInvoice(contractId, invoiceId);
        lockAdjustmentRequest(actor, key);
        String reason = request.reason().strip();
        var replacement = request.replacement() == null ? null : normalizeInvoice(request.replacement());
        String hash = fingerprint(new InvoiceCorrection(invoiceId, reason, replacement));
        var prior = mapper.findInvoiceAdjustment(actor.getId(), key);
        if (prior != null) return replay(prior, hash);
        requireReplacementPermission(actor, replacement);
        mapper.lockInvoice(invoiceId);
        var invoice = requireInvoice(contractId, invoiceId);
        if (invoice.allocated().signum() > 0) {
            throw conflict("PLATFORM_INVOICE_HAS_RECEIPTS", "배분된 입금을 먼저 취소해야 합니다.");
        }
        if (mapper.cancelInvoice(invoiceId) == 0) {
            throw conflict("PLATFORM_INVOICE_NOT_CONFIRMED", "확정된 청구만 취소할 수 있습니다.");
        }
        UUID replacementId = replacement == null ? null : UUID.randomUUID();
        if (replacement != null) {
            mapper.insertInvoice(contractId, replacementId, actor.getId(), null, null, replacement);
        }
        mapper.insertInvoiceAdjustment(invoiceId, replacementId, reason, actor.getId(), key, hash);
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_INVOICE_ADJUST", "PLATFORM_CONTRACT",
                contractId.toString(), "SUCCESS", Map.of("invoiceId", invoiceId.toString(), "replaced", replacement != null));
        return invoiceId;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID adjustReceipt(EduUserPrincipal actor, UUID contractId, UUID receiptId, UUID key, ReceiptAdjustment request) {
        requireContract(actor, contractId);
        requireReceipt(contractId, receiptId);
        lockAdjustmentRequest(actor, key);
        String reason = request.reason().strip();
        var replacement = request.replacement() == null ? null : normalizeBatch(request.replacement());
        String hash = fingerprint(new ReceiptCorrection(receiptId, reason, replacement));
        var prior = mapper.findReceiptAdjustment(actor.getId(), key);
        if (prior != null) return replay(prior, hash);
        requireReplacementPermission(actor, replacement);

        mapper.lockAdjustment("platform-receipt:" + receiptId);
        var original = requireReceipt(contractId, receiptId);
        if (!original.active()) throw conflict("PLATFORM_RECEIPT_NOT_CONFIRMED", "이미 취소됐거나 취소할 수 없는 입금입니다.");
        var invoiceIds = new TreeSet<>(mapper.receiptInvoices(receiptId));
        if (replacement != null) replacement.allocations().forEach(item -> invoiceIds.add(item.invoiceId()));
        lockInvoices(contractId, invoiceIds);

        UUID reversalId = UUID.randomUUID();
        mapper.reverseReceipt(reversalId, receiptId, original.amount());
        UUID replacementId = replacement == null ? null : storeBatch(actor, contractId, null, null, replacement);
        mapper.insertReceiptAdjustment(receiptId, reversalId, replacementId, reason, actor.getId(), key, hash);
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_RECEIPT_ADJUST", "PLATFORM_CONTRACT",
                contractId.toString(), "SUCCESS", Map.of("receiptId", receiptId.toString(), "replaced", replacement != null));
        return receiptId;
    }

    private UUID storeBatch(EduUserPrincipal actor, UUID contractId, UUID key, String hash, BatchReceiptRequest fields) {
        for (var allocation : fields.allocations()) {
            requireCapacity(requireInvoice(contractId, allocation.invoiceId()), allocation.amount());
        }
        UUID id = UUID.randomUUID();
        if (mapper.insertReceipt(id, actor.getId(), key, hash,
                new ReceiptRequest(fields.referenceNo(), fields.receivedAt(), fields.amount())) == 0) {
            var prior = key == null ? null : mapper.findBatchReceiptCreation(contractId, actor.getId(), key);
            if (prior != null) return replay(prior, hash);
            throw conflict("PLATFORM_RECEIPT_DUPLICATE", "이미 사용된 입금 참조번호 또는 등록 키입니다.");
        }
        for (var allocation : fields.allocations()) {
            mapper.insertAllocation(id, allocation.invoiceId(), allocation.amount());
        }
        audit.record(actor.getId(), actor.getLoginId(), "PLATFORM_RECEIPT_CREATE", "PLATFORM_CONTRACT",
                contractId.toString(), "SUCCESS", Map.of("receiptId", id.toString(), "invoiceCount", fields.allocations().size()));
        return id;
    }

    private static BatchReceiptRequest normalizeBatch(BatchReceiptRequest request) {
        var allocations = request.allocations().stream().sorted(Comparator.comparing(Allocation::invoiceId)).toList();
        if (allocations.size() != allocations.stream().map(Allocation::invoiceId).distinct().count()) {
            throw conflict("PLATFORM_RECEIPT_DUPLICATE_INVOICE", "같은 청구를 한 번만 선택할 수 있습니다.");
        }
        var allocated = allocations.stream().map(Allocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (allocated.compareTo(request.amount()) != 0) {
            throw conflict("PLATFORM_RECEIPT_AMOUNT_MISMATCH", "배분액 합계가 입금액과 같아야 합니다.");
        }
        return new BatchReceiptRequest(clean(request.referenceNo()),
                request.receivedAt().withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS),
                request.amount(), allocations);
    }

    private static InvoiceRequest normalizeInvoice(InvoiceRequest request) {
        if (request.dueDate() != null && request.dueDate().isBefore(request.issuedOn())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLATFORM_INVOICE_INVALID_PERIOD", "납부기한은 청구일 이후여야 합니다.");
        }
        return new InvoiceRequest(clean(request.invoiceNo()), request.issuedOn(), request.dueDate(), request.amount());
    }

    private static void requireCapacity(Invoice invoice, BigDecimal amount) {
        if (!"CONFIRMED".equals(invoice.status())) {
            throw conflict("PLATFORM_INVOICE_NOT_CONFIRMED", "확정된 청구에만 입금을 등록할 수 있습니다.");
        }
        if (amount.compareTo(invoice.amount().subtract(invoice.allocated())) > 0) {
            throw conflict("PLATFORM_RECEIPT_EXCEEDS_BALANCE", "입금액이 이 청구의 미수금을 초과합니다.");
        }
    }

    private void lockInvoices(UUID contractId, Collection<UUID> invoiceIds) {
        for (UUID invoiceId : new TreeSet<>(invoiceIds)) {
            requireInvoice(contractId, invoiceId);
            mapper.lockInvoice(invoiceId);
        }
    }

    private ReceiptState requireReceipt(UUID contractId, UUID receiptId) {
        var receipt = mapper.findContractReceipt(contractId, receiptId);
        if (receipt != null) return receipt;
        throw new BusinessException(HttpStatus.NOT_FOUND, "PLATFORM_RECEIPT_NOT_FOUND", "이 계약에서 취소할 수 있는 입금을 찾을 수 없습니다.");
    }

    private void lockAdjustmentRequest(EduUserPrincipal actor, UUID key) {
        mapper.lockAdjustment("platform-billing-adjustment:" + actor.getId() + ":" + key);
    }

    private static void requireReplacementPermission(EduUserPrincipal actor, Object replacement) {
        if (replacement != null && !actor.hasPermission("PLATFORM_BILLING", "CREATE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PLATFORM_BILLING_CREATE_REQUIRED", "대체 원장을 등록할 권한이 필요합니다.");
        }
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }

    private record InvoiceCorrection(UUID id, String reason, InvoiceRequest replacement) { }
    private record ReceiptCorrection(UUID id, String reason, BatchReceiptRequest replacement) { }

    private PlatformContractWrite.Detail requireContract(EduUserPrincipal actor, UUID contractId) {
        if (!actor.hasPermission("PLATFORM_CONTRACT", "READ_FINANCE")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PLATFORM_BILLING_FINANCE_REQUIRED", "플랫폼 재무 조회 권한이 필요합니다.");
        }
        return contracts.detail(actor, contractId);
    }

    private Invoice requireInvoice(UUID contractId, UUID invoiceId) {
        var invoice = mapper.findInvoice(contractId, invoiceId);
        if (invoice != null) return invoice;
        throw new BusinessException(HttpStatus.NOT_FOUND, "PLATFORM_INVOICE_NOT_FOUND", "이 계약에서 접근 가능한 청구를 찾을 수 없습니다.");
    }

    private String fingerprint(Object fields) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(fields)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID replay(Creation prior, String fingerprint) {
        if (prior.fingerprint().equals(fingerprint)) return prior.id();
        throw reused();
    }

    private static BusinessException reused() {
        return new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 등록에 사용한 요청 키입니다.");
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
