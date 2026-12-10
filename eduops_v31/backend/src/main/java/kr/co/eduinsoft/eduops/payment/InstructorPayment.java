package kr.co.eduinsoft.eduops.payment;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class InstructorPayment {
    private InstructorPayment() { }

    public record Draft(@NotNull UUID runId, @NotNull UUID payeeId, @NotBlank @Size(max = 300) String purpose,
            @Size(max = 100) String paymentKind, @Size(max = 2000) String note, @Valid Amounts amounts) { }

    public record Amounts(
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal baseFee,
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal materialFee,
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal otherAmount,
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal reimbursedAmount) { }

    public record RunOption(UUID id, String organizationName, String courseName, int businessYear, String seasonCode,
                            LocalDate startDate, LocalDate endDate, String timeSlot) { }
    public record PayeeOption(UUID id, String name) { }
    public record Creation(UUID id, String fingerprint) { }

    public record Totals(BigDecimal baseFee, BigDecimal materialFee, BigDecimal reimbursedAmount,
            long missingBaseFee, long missingMaterialFee, long missingReimbursedAmount) { }

    public record Row(UUID id, int businessYear, String seasonCode, String organizationName, String paymentKind,
            String purpose, String payeeName, String courseName, String originalPeriod,
            LocalDate lectureStartDate, LocalDate lectureEndDate, String taxMode, String status, LocalDate paidDate,
            String note, long version, boolean ownRequest,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal baseFee,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal materialFee,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal otherAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal reimbursedAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal withholdingBase,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal vatAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal withholdingTax,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal netExpected,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal sourceNet,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal actualPaid) { }
}
