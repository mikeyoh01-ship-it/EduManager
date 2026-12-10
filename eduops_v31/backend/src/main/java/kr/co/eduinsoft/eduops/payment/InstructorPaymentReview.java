package kr.co.eduinsoft.eduops.payment;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class InstructorPaymentReview {
    private InstructorPaymentReview() { }

    public enum TaxMode { PERSON_33, PERSON_88, VAT_EXTRA, VAT_INCLUDED, EXEMPT }

    public record Request(@NotNull @PositiveOrZero Long version, @NotNull TaxMode taxMode,
            @NotBlank @Size(max = 100) String taxRuleVersion, @NotBlank @Size(max = 120) String evidenceRef,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal withholdingBase,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal incomeTax,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal localTax,
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal supplyAmount,
            @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal vatAmount,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal grossAmount,
            @NotNull @Positive @Digits(integer = 18, fraction = 0) BigDecimal netExpected) { }

    public record Saved(String taxMode, String taxRuleVersion, String evidenceRef,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal withholdingBase,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal incomeTax,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal localTax,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal supplyAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal vatAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal grossAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal netExpected) { }

    public record Editor(long version, List<String> approvedRuleVersions, Saved result) { }
    public record AccountRequest(@NotNull @PositiveOrZero Long version, @NotNull UUID accountVersionId) { }
    public record AccountOption(UUID id, int revisionNo) { }
    public record Accounts(long version, UUID selectedId, List<AccountOption> versions) { }
}
