package kr.co.eduinsoft.eduops.platform;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PlatformContractWrite {
    private PlatformContractWrite() { }

    public record Fields(@NotNull UUID organizationId, @NotNull @Min(2000) @Max(2200) Integer businessYear,
            UUID productId, @Size(max = 200) String serviceName, LocalDate startDate, LocalDate endDate,
            @Size(max = 2000) String scopeNote, @Size(max = 100) String status,
            @Size(max = 100) String reportStatus, UUID ownerId, @Valid Finance finance) { }

    public record Finance(@PositiveOrZero @Digits(integer = 18, fraction = 0)
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal revenue,
            @Size(max = 100) String settlementStatus, @Size(max = 100) String invoiceStatus) { }

    public record Update(@NotNull @PositiveOrZero Long version, @Valid @NotNull Fields contract) { }

    public record Detail(UUID id, UUID organizationId, String organizationName, int businessYear,
            UUID productId, String productName, String serviceName, LocalDate startDate, LocalDate endDate,
            String scopeNote, String status, String reportStatus, UUID ownerId, String ownerName, long version,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal revenue, String settlementStatus, String invoiceStatus) { }

    public record Option(UUID id, String name) { }
    public record Options(List<Option> organizations, List<Option> products, List<Integer> years) { }
    public record Creation(UUID id, String fingerprint) { }
}
