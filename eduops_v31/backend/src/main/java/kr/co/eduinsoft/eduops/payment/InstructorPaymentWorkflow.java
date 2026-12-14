package kr.co.eduinsoft.eduops.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class InstructorPaymentWorkflow {
    private InstructorPaymentWorkflow() { }

    public enum Step {
        SUBMIT("DRAFT", "SUBMITTED"),
        REVIEW("SUBMITTED", "REVIEWED"),
        APPROVE("REVIEWED", "APPROVED");

        private final String priorStatus;
        private final String status;

        Step(String priorStatus, String status) {
            this.priorStatus = priorStatus;
            this.status = status;
        }

        public String getPriorStatus() { return priorStatus; }
        public String getStatus() { return status; }
    }

    public record Edit(@NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 300) String purpose, @Size(max = 100) String paymentKind,
            @Size(max = 2000) String note, @Valid InstructorPayment.Amounts amounts) { }

    public record Advance(@NotNull @PositiveOrZero Long version) { }
    public record BatchItem(@NotNull UUID id, @NotNull @PositiveOrZero Long version) { }
    public record BatchRequest(@NotNull @Positive Integer businessYear,
            @NotNull @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String seasonCode,
            @NotNull @Size(min = 1, max = 100) java.util.List<@NotNull @Valid BatchItem> items) { }
    public record BatchResult(int batchNo, int count) { }
    public record Transfer(@NotNull @PositiveOrZero Long version,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount,
            @NotNull LocalDate paidDate,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}") String transferRef,
            @AssertTrue boolean evidenceChecked, Boolean partial) {
        public Transfer {
            partial = Boolean.TRUE.equals(partial);
        }
    }
    public enum ReversalReason { ENTRY_ERROR, DUPLICATE, RETURNED }
    public record Replacement(@NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal amount,
            @NotNull LocalDate paidDate,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}") String transferRef) { }
    public record Reversal(@NotNull @PositiveOrZero Long version, @NotNull UUID paymentId,
            @NotNull ReversalReason reason, @AssertTrue boolean evidenceChecked, @Valid Replacement replacement) { }
    public record TransferEntry(UUID paymentId, String amount, LocalDate paidDate, String transferRef,
            LocalDate reversedDate, String reason, String replacementRef) { }
    public record Result(String status, long version) { }
    public enum TaxStep { FILE, PAY }
    public record RemittanceRequest(@NotNull @PositiveOrZero Long version, @NotNull TaxStep step,
            @NotBlank @Pattern(regexp = "[1-9][0-9]{3}-(0[1-9]|1[0-2])") String taxMonth,
            @NotNull LocalDate date, @AssertTrue boolean evidenceChecked) { }
    public record Remittance(String status, String taxMonth, String incomeTax, String localTax,
            LocalDate filedDate, LocalDate paidDate, long version) { }
    public record SavedTransition(UUID paymentId, Step action, long priorVersion) { }

    public record State(String status, long version, UUID requestedBy, boolean payeeActive, boolean hasAccountVersion,
            boolean hasTaxReview, UUID accountVersionId, UUID payeeId, String taxMode, String taxRuleVersion, BigDecimal grossAmount, BigDecimal incomeTax, BigDecimal localTax,
            BigDecimal netExpected, BigDecimal baseFee, BigDecimal materialFee, BigDecimal otherAmount,
            BigDecimal reimbursedAmount, BigDecimal sourceNet, BigDecimal actualPaid,
            BigDecimal supplyAmount, BigDecimal vatAmount) {
        public boolean matchesGross(String mode, BigDecimal supply, BigDecimal vat, BigDecimal gross) {
            BigDecimal fees = orZero(baseFee).add(orZero(materialFee)).add(orZero(otherAmount));
            BigDecimal expenses = orZero(reimbursedAmount);
            if ("VAT_EXTRA".equals(mode) || "VAT_INCLUDED".equals(mode)) {
                if (supply == null || vat == null || supply.signum() < 0 || vat.signum() < 0) return false;
                BigDecimal inclusive = supply.add(vat);
                return fees.compareTo("VAT_EXTRA".equals(mode) ? supply : inclusive) == 0
                        && inclusive.add(expenses).compareTo(gross) == 0;
            }
            return ("PERSON_33".equals(mode) || "PERSON_88".equals(mode) || "EXEMPT".equals(mode))
                    && orZero(vat).signum() == 0 && fees.add(expenses).compareTo(gross) == 0;
        }

        private static BigDecimal orZero(BigDecimal amount) {
            return amount == null ? BigDecimal.ZERO : amount;
        }
    }
}
