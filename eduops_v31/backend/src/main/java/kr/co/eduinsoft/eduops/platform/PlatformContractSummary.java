package kr.co.eduinsoft.eduops.platform;

import com.fasterxml.jackson.annotation.JsonGetter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record PlatformContractSummary(
        UUID id, String organizationName, int businessYear, String serviceName,
        LocalDate startDate, LocalDate endDate, String status, String settlementStatus,
        BigDecimal revenue, LocalDate renewalDueDate, Integer renewalLeadDays
) {
    @JsonGetter("revenueExact")
    public String revenueExact() {
        return revenue == null ? null : revenue.toPlainString();
    }
}
