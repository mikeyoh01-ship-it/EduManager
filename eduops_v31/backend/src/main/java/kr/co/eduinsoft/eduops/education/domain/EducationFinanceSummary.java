package kr.co.eduinsoft.eduops.education.domain;

public record EducationFinanceSummary(String revenue, String contractedInstructorFee,
                                      long missingRevenueCount, long missingContractedInstructorFeeCount,
                                      long settlementDelayedCount) {
    public record Period(String seasonCode, String revenue, String contractedInstructorFee,
                         long missingRevenueCount, long missingContractedInstructorFeeCount) {}

    public record Year(int businessYear, String revenue, String contractedInstructorFee,
                       long missingRevenueCount, long missingContractedInstructorFeeCount) {}
}
