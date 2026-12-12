package kr.co.eduinsoft.eduops.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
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
    public record Result(String status, long version) { }
    public record SavedTransition(UUID paymentId, Step action, long priorVersion) { }

    public record State(String status, long version, UUID requestedBy, boolean payeeActive, boolean hasAccountVersion,
            boolean hasTaxReview, UUID accountVersionId, UUID payeeId, String taxMode, String taxRuleVersion, BigDecimal grossAmount, BigDecimal incomeTax, BigDecimal localTax,
            BigDecimal netExpected, BigDecimal baseFee, BigDecimal materialFee, BigDecimal otherAmount,
            BigDecimal reimbursedAmount, BigDecimal sourceNet, BigDecimal actualPaid) { }
}
