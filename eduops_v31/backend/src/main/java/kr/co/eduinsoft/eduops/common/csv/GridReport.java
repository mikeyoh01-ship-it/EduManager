package kr.co.eduinsoft.eduops.common.csv;

import kr.co.eduinsoft.eduops.books.BookOrderRow;
import kr.co.eduinsoft.eduops.course.domain.CourseSummary;
import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.instructor.Instructor;
import kr.co.eduinsoft.eduops.organization.domain.OrganizationSummary;
import kr.co.eduinsoft.eduops.payment.InstructorPayment;
import kr.co.eduinsoft.eduops.platform.PlatformContractSummary;
import kr.co.eduinsoft.eduops.task.TaskRow;

import java.time.LocalDate;
import java.util.Map;
import java.util.function.Function;

import static java.util.Map.entry;

public record GridReport<T>(String resource, String filename, Map<String, Column<T>> columns) {
    public record Column<T>(String title, boolean financial, Function<T, Object> value) {}

    public static final GridReport<BookOrderRow> BOOK_ORDER = new GridReport<>("BOOK_ORDER", "book-orders", Map.ofEntries(
            entry("businessYear", new Column<>("업무연도", false, BookOrderRow::businessYear)),
            entry("seasonCode", new Column<>("분기", false, r -> label(r.seasonCode()))),
            entry("organizationName", new Column<>("기관", false, BookOrderRow::organizationName)),
            entry("courseName", new Column<>("과정", false, BookOrderRow::courseName)),
            entry("bookTitle", new Column<>("도서", false, BookOrderRow::bookTitle)),
            entry("quantity", new Column<>("부수", false, BookOrderRow::quantity)),
            entry("unitPrice", new Column<>("주문 단가", true, BookOrderRow::unitPrice)),
            entry("amount", new Column<>("품목 주문액", true, BookOrderRow::amount)),
            entry("orderDate", new Column<>("주문일", false, BookOrderRow::orderDate)),
            entry("supplierName", new Column<>("공급처", false, BookOrderRow::supplierName)),
            entry("shippedDate", new Column<>("최근 출고일", false, BookOrderRow::shippedDate)),
            entry("status", new Column<>("주문 상태", false, r -> label(r.status()))),
            entry("note", new Column<>("비고", false, BookOrderRow::note))));

    public static final GridReport<CourseRunSummary> COURSE_RUN = new GridReport<>("COURSE_RUN", "course-runs", Map.ofEntries(
            entry("businessYear", new Column<>("연도", false, CourseRunSummary::businessYear)),
            entry("seasonCode", new Column<>("분기", false, r -> label(r.seasonCode()))),
            entry("organizationName", new Column<>("기관", false, CourseRunSummary::organizationName)),
            entry("courseName", new Column<>("과정명", false, CourseRunSummary::courseName)),
            entry("startDate", new Column<>("교육기간", false, r -> r.startDate() == null || r.endDate() == null ? "미정" : period(r.startDate(), r.endDate()))),
            entry("timeSlot", new Column<>("시간대", false, CourseRunSummary::timeSlot)),
            entry("lectureHours", new Column<>("강의시간", false, CourseRunSummary::lectureHours)),
            entry("headcount", new Column<>("인원", false, CourseRunSummary::headcount)),
            entry("deliveryMode", new Column<>("교육방식", false, CourseRunSummary::deliveryMode)),
            entry("textbookNote", new Column<>("교재", false, CourseRunSummary::textbookNote)),
            entry("instructorNames", new Column<>("강사", false, CourseRunSummary::instructorNames)),
            entry("ownerName", new Column<>("운영담당", false, CourseRunSummary::ownerName)),
            entry("invoiceStatus", new Column<>("계산서", true, r -> courseStatus(r.invoiceStatus()))),
            entry("confirmedBookCost", new Column<>("확정 교재비", true, CourseRunSummary::confirmedBookCost)),
            entry("paymentLedgerStatus", new Column<>("지급 원장 상태", true, r -> courseStatus(r.paymentLedgerStatus()))),
            entry("instructorPaymentStatus", new Column<>("강사료 지급", true, r -> courseStatus(r.instructorPaymentStatus()))),
            entry("reportStatus", new Column<>("결과보고", false, r -> courseStatus(r.reportStatus()))),
            entry("contractStatus", new Column<>("계약서", false, r -> courseStatus(r.contractStatus()))),
            entry("performanceCertificateStatus", new Column<>("실적증명", false, r -> courseStatus(r.performanceCertificateStatus()))),
            entry("status", new Column<>("진행상태", false, r -> label(r.status()))),
            entry("settlementStatus", new Column<>("정산 상태", true, r -> "PARTIAL".equals(r.settlementStatus()) ? "부분 입금" : label(r.settlementStatus()))),
            entry("settlementDelayed", new Column<>("정산 지연", true, r -> Boolean.TRUE.equals(r.settlementDelayed()) ? "정산 지연" : "")),
            entry("revenue", new Column<>("매출", true, CourseRunSummary::revenue)),
            entry("contractedInstructorFee", new Column<>("계약 강사료", true, CourseRunSummary::contractedInstructorFee)),
            entry("plannedBookCost", new Column<>("예정 교재비", true, CourseRunSummary::plannedBookCost))));

    public static final GridReport<Instructor> INSTRUCTOR = new GridReport<>("INSTRUCTOR", "instructors", Map.ofEntries(
            entry("name", new Column<>("강사명", false, Instructor::name)),
            entry("primarySkill", new Column<>("주강의 분야", false, Instructor::primarySkill)),
            entry("skills", new Column<>("보조 분야", false, r -> r.skills() == null ? "" : String.join(", ", r.skills()))),
            entry("region", new Column<>("지역", false, Instructor::region)),
            entry("education", new Column<>("학력", false, Instructor::education)),
            entry("school", new Column<>("학교", false, Instructor::school)),
            entry("note", new Column<>("비고", false, Instructor::note)),
            entry("active", new Column<>("상태", false, r -> r.active() ? "활성" : "중지"))));

    public static final GridReport<PlatformContractSummary> PLATFORM_CONTRACT = new GridReport<>("PLATFORM_CONTRACT", "platform-contracts", Map.ofEntries(
            entry("businessYear", new Column<>("연도", false, PlatformContractSummary::businessYear)),
            entry("organizationName", new Column<>("기관", false, PlatformContractSummary::organizationName)),
            entry("serviceName", new Column<>("서비스", false, PlatformContractSummary::serviceName)),
            entry("startDate", new Column<>("계약 시작일", false, PlatformContractSummary::startDate)),
            entry("endDate", new Column<>("계약 종료일", false, PlatformContractSummary::endDate)),
            entry("status", new Column<>("계약 상태", false, PlatformContractSummary::status)),
            entry("renewalLeadDays", new Column<>("갱신 알림", false, r -> r.renewalLeadDays() == null ? "" : "종료 " + r.renewalLeadDays() + "일 전")),
            entry("revenue", new Column<>("플랫폼 매출", true, PlatformContractSummary::revenue)),
            entry("settlementStatus", new Column<>("정산 상태", true, PlatformContractSummary::settlementStatus))));

    public static final GridReport<InstructorPayment.Row> INSTRUCTOR_PAYMENT = new GridReport<>("INSTRUCTOR_PAYMENT", "instructor-payments", Map.ofEntries(
            entry("businessYear", new Column<>("연도", false, InstructorPayment.Row::businessYear)),
            entry("seasonCode", new Column<>("분기", false, r -> label(r.seasonCode()))),
            entry("paymentKind", new Column<>("지급구분", false, InstructorPayment.Row::paymentKind)),
            entry("organizationName", new Column<>("기관", false, InstructorPayment.Row::organizationName)),
            entry("purpose", new Column<>("지급사유", false, InstructorPayment.Row::purpose)),
            entry("payeeName", new Column<>("지급대상", false, InstructorPayment.Row::payeeName)),
            entry("courseName", new Column<>("교육", false, InstructorPayment.Row::courseName)),
            entry("originalPeriod", new Column<>("강의기간", false, r -> r.originalPeriod() != null && !r.originalPeriod().isBlank() ? r.originalPeriod() : period(r.lectureStartDate(), r.lectureEndDate()))),
            entry("taxMode", new Column<>("세무구분", false, r -> label(r.taxMode()))),
            entry("baseFee", new Column<>("기본금액", true, InstructorPayment.Row::baseFee)),
            entry("materialFee", new Column<>("교안비", true, InstructorPayment.Row::materialFee)),
            entry("otherAmount", new Column<>("기타비용", true, InstructorPayment.Row::otherAmount)),
            entry("reimbursedAmount", new Column<>("실비", true, InstructorPayment.Row::reimbursedAmount)),
            entry("withholdingBase", new Column<>("과세대상", true, InstructorPayment.Row::withholdingBase)),
            entry("vatAmount", new Column<>("VAT", true, InstructorPayment.Row::vatAmount)),
            entry("withholdingTax", new Column<>("원천징수액", true, InstructorPayment.Row::withholdingTax)),
            entry("netExpected", new Column<>("실지급 예정액", true, InstructorPayment.Row::netExpected)),
            entry("sourceNet", new Column<>("원본 실지급액", true, InstructorPayment.Row::sourceNet)),
            entry("actualPaid", new Column<>("실제 지급액", true, InstructorPayment.Row::actualPaid)),
            entry("status", new Column<>("상태", false, r -> label(r.status()))),
            entry("batchNo", new Column<>("지급 차수", true, InstructorPayment.Row::batchNo)),
            entry("paidDate", new Column<>("지급일", true, InstructorPayment.Row::paidDate)),
            entry("note", new Column<>("비고", false, InstructorPayment.Row::note))));

    public static final GridReport<TaskRow> TASK = new GridReport<>("TASK", "tasks", Map.ofEntries(
            entry("taskType", new Column<>("업무", false, r -> r.renewalLeadDays() == null ? label(r.taskType()) : "플랫폼 갱신 · " + r.renewalLeadDays() + "일 전")),
            entry("organization", new Column<>("기관", false, TaskRow::organization)),
            entry("subject", new Column<>("교육·계약", false, TaskRow::subject)),
            entry("source", new Column<>("구분", false, r -> "EDUCATION".equals(r.source()) ? "교육" : "플랫폼")),
            entry("dueDate", new Column<>("기한", false, r -> (r.dueDate() == null ? "미정" : r.dueDate().toString()) + (r.overdue() ? " 지연" : ""))),
            entry("owner", new Column<>("담당자", false, TaskRow::owner)),
            entry("settlementDelayed", new Column<>("정산 지연", true, r -> Boolean.TRUE.equals(r.settlementDelayed()) ? "정산 지연" : "")),
            entry("status", new Column<>("상태", false, r -> label(r.status())))));

    public static final GridReport<OrganizationSummary> ORGANIZATION_HISTORY = new GridReport<>("ORGANIZATION_HISTORY", "organizations", Map.ofEntries(
            entry("name", new Column<>("기관명", false, OrganizationSummary::name)),
            entry("active", new Column<>("상태", false, r -> r.active() ? "사용중" : "사용중지"))));

    public static final GridReport<CourseSummary> COURSE_MASTER = new GridReport<>("COURSE_MASTER", "courses", Map.ofEntries(
            entry("code", new Column<>("과정코드", false, CourseSummary::code)),
            entry("name", new Column<>("과정명", false, CourseSummary::name)),
            entry("category", new Column<>("분류", false, CourseSummary::category)),
            entry("defaultHours", new Column<>("기본시간", false, CourseSummary::defaultHours)),
            entry("revisionNo", new Column<>("개정", false, r -> "v" + r.revisionNo())),
            entry("active", new Column<>("상태", false, r -> r.active() ? "사용중" : "중지"))));

    private static String period(LocalDate start, LocalDate end) {
        if (start == null && end == null) return "미확인";
        if (start == null || end == null) return String.valueOf(start == null ? end : start);
        return start + " ~ " + end;
    }

    private static String courseStatus(String code) {
        if (code == null || code.isBlank()) return "미확인";
        return switch (code) {
            case "COMPLETE", "COMPLETED" -> "완료";
            case "ISSUED" -> "발행";
            case "SIGNED" -> "서명 완료";
            case "SUBMITTED" -> "제출";
            default -> label(code);
        };
    }

    private static String label(String code) {
        if (code == null) return "";
        return switch (code) {
            case "WINTER" -> "동계";
            case "FIRST_HALF" -> "상반기";
            case "SUMMER" -> "하계";
            case "SECOND_HALF" -> "하반기";
            case "UNCLASSIFIED" -> "미분류";
            case "PROPOSED" -> "제안";
            case "NEGOTIATING" -> "협의";
            case "CONFIRMED" -> "확정";
            case "PREPARING" -> "준비";
            case "RUNNING" -> "진행";
            case "ENDED" -> "종료";
            case "CANCELLED" -> "취소";
            case "CLOSED" -> "마감";
            case "DRAFT" -> "초안";
            case "SUBMITTED" -> "요청";
            case "REVIEWED" -> "검토";
            case "APPROVED" -> "승인";
            case "PARTIAL" -> "부분 지급";
            case "PAID" -> "지급 완료";
            case "REVERSED" -> "취소·정정";
            case "REVIEW_REQUIRED" -> "검토 필요";
            case "PERSON_33" -> "개인 3.3%";
            case "PERSON_88" -> "개인 8.8%";
            case "VAT_EXTRA" -> "VAT 별도";
            case "VAT_INCLUDED" -> "VAT 포함";
            case "EXEMPT" -> "면세";
            case "REVIEW" -> "검토 필요";
            case "UNKNOWN" -> "미확인";
            case "PLANNED" -> "예정";
            case "IN_PROGRESS" -> "진행";
            case "UNBILLED" -> "미청구";
            case "BILLED" -> "청구";
            case "COMPLETE" -> "정산 완료";
            case "COMPLETED" -> "완료";
            case "NOT_APPLICABLE" -> "해당 없음";
            case "INSTRUCTOR_CONTRACT" -> "강사 계약";
            case "BOOK_ORDER" -> "교재 발주";
            case "LMS_SETUP" -> "LMS 개설";
            case "TRAINING_NOTICE" -> "교육 안내";
            case "ATTENDANCE_REVIEW" -> "출결 확인";
            case "COURSE_COMPLETION" -> "수료 처리";
            case "SATISFACTION_SURVEY" -> "만족도 조사";
            case "RESULT_REPORT" -> "결과보고";
            case "TAX_INVOICE" -> "계산서 발행";
            case "PAYMENT_RECEIPT" -> "입금";
            case "INSTRUCTOR_PAYMENT_DUE" -> "강사료 지급";
            case "PERFORMANCE_CERTIFICATE" -> "실적증명";
            default -> code;
        };
    }
}
