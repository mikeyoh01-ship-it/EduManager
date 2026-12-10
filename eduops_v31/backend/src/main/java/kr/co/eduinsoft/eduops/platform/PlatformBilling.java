package kr.co.eduinsoft.eduops.platform;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class PlatformBilling {
    private PlatformBilling() { }

    public record InvoiceRequest(@Size(max = 100) String invoiceNo, @NotNull LocalDate issuedOn, LocalDate dueDate,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount) { }

    public record ReceiptRequest(@Size(max = 100) String referenceNo, @NotNull OffsetDateTime receivedAt,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount) { }

    public record Allocation(@NotNull UUID invoiceId,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount) { }

    public record BatchReceiptRequest(@Size(max = 100) String referenceNo, @NotNull OffsetDateTime receivedAt,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount,
            @NotNull @Size(min = 1, max = 50) List<@Valid @NotNull Allocation> allocations) { }

    public record InvoiceAdjustment(@NotBlank @Size(max = 300) String reason, @Valid InvoiceRequest replacement) { }
    public record ReceiptAdjustment(@NotBlank @Size(max = 300) String reason, @Valid BatchReceiptRequest replacement) { }
    public record ReceiptState(BigDecimal amount, boolean active) { }

    public record Invoice(UUID id, String invoiceNo, LocalDate issuedOn, LocalDate dueDate, String status,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal allocated, String adjustmentReason, UUID replacementId) { }

    public record Receipt(UUID id, UUID invoiceId, OffsetDateTime receivedAt, String status, boolean effective,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal allocated, boolean adjustable, String adjustmentReason, UUID replacementId) { }

    public record Ledger(String organizationName, String serviceName,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal contractAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal billed,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal received,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal receivable,
            List<Invoice> invoices, List<Receipt> receipts) { }

    public record Creation(UUID id, String fingerprint) { }
}
