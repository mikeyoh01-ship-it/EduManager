package kr.co.eduinsoft.eduops.education.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record CourseRunSummary(UUID id, UUID organizationId, String organizationName, UUID courseId,
        UUID revisionId, String courseName, int businessYear, String seasonCode, LocalDate startDate,
        LocalDate endDate, String scheduleStatus, String timeSlot, BigDecimal lectureHours, Integer headcount,
        String deliveryMode, String textbookNote, String status, long version, BigDecimal revenue,
        BigDecimal contractedInstructorFee, BigDecimal plannedBookCost, Boolean settlementDelayed, String settlementStatus,
        String instructorNames, String ownerName, String invoiceStatus, String instructorPaymentStatus,
        String reportStatus, String contractStatus, String performanceCertificateStatus,
        String confirmedBookCost, String paymentLedgerStatus, String followUpStatus) { }
