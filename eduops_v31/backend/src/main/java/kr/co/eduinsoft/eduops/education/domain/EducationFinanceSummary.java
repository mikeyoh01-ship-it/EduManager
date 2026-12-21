package kr.co.eduinsoft.eduops.education.domain;

public record EducationFinanceSummary(String revenue, String contractedInstructorFee,
                                      long missingRevenueCount, long missingContractedInstructorFeeCount,
                                      long settlementDelayedCount, long unsettledCount, Long unpaidCount,
                                      Long paymentMismatchCount, Long bookMismatchCount,
                                      long myUnsettledCount, Long myUnpaidCount) {
    public record Period(String seasonCode, String revenue, String contractedInstructorFee,
                         long missingRevenueCount, long missingContractedInstructorFeeCount) {}

    public record Year(int businessYear, String revenue, String contractedInstructorFee,
                       long missingRevenueCount, long missingContractedInstructorFeeCount) {}
}
