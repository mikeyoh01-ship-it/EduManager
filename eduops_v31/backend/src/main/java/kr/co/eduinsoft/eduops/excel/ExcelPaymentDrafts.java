package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.payment.InstructorPayment.Amounts;
import kr.co.eduinsoft.eduops.payment.InstructorPayment.Draft;
import kr.co.eduinsoft.eduops.payment.InstructorPayment.PayeeOption;
import kr.co.eduinsoft.eduops.payment.InstructorPayment.RunOption;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static kr.co.eduinsoft.eduops.excel.ExcelImportService.addIssue;
import static kr.co.eduinsoft.eduops.excel.ExcelImportService.rowNumber;
import static kr.co.eduinsoft.eduops.excel.ExcelImportService.rowText;
import static kr.co.eduinsoft.eduops.excel.ImportTemplate.PAYMENTS;

@Component
class ExcelPaymentDrafts {
    private final InstructorPaymentService payments;

    ExcelPaymentDrafts(InstructorPaymentService payments) {
        this.payments = payments;
    }

    static PaymentRow parse(Row row) {
        var amounts = new Amounts(rowNumber(PAYMENTS, row, "기본금액"), rowNumber(PAYMENTS, row, "교안제작비"),
                null, rowNumber(PAYMENTS, row, "실비"));
        var draft = new Draft(UUID.fromString(rowText(PAYMENTS, row, "교육 개설 ID")),
                UUID.fromString(rowText(PAYMENTS, row, "지급대상 ID")), rowText(PAYMENTS, row, "지급사유"),
                rowText(PAYMENTS, row, "지급구분"), rowText(PAYMENTS, row, "비고"), amounts);
        var year = rowNumber(PAYMENTS, row, "연도");
        var season = row.getCell(PAYMENTS.headers.indexOf("교육분기"));
        return new PaymentRow(row.getRowNum() + 1, draft, year == null ? null : year.intValueExact(),
                season == null || ExcelImportValues.text(season).isBlank() ? null : ExcelImportValues.season(season),
                rowText(PAYMENTS, row, "기관"), rowText(PAYMENTS, row, "지급대상"));
    }

    ExcelImportService.Validation validate(EduUserPrincipal actor, ExcelImportService.Validation input,
                                           List<PaymentRow> rows) {
        if (rows.isEmpty() || input.errorCount() != 0) return input;
        Map<UUID, RunOption> runs = new HashMap<>();
        for (var run : payments.runs(actor)) runs.put(run.id(), run);
        Map<UUID, Map<UUID, String>> payeesByRun = new HashMap<>();
        Set<Draft> seen = new HashSet<>();
        var issues = new ArrayList<>(input.issues());
        int errors = input.errorCount();
        for (var row : rows) {
            var run = runs.get(row.draft().runId());
            if (run == null) {
                errors += addIssue(issues, row.number(), "교육 개설 ID", "식별자 목록에서 등록 가능한 교육을 선택하세요.");
                continue;
            }
            if ((row.year() != null && row.year() != run.businessYear())
                    || differs(row.season(), run.seasonCode()) || differs(row.organization(), run.organizationName())) {
                errors += addIssue(issues, row.number(), "교육 개설 ID", "교육 ID가 입력한 연도·교육분기·기관과 일치하는지 확인하세요.");
            }
            String payee = payeesByRun.computeIfAbsent(run.id(), id -> {
                Map<UUID, String> names = new HashMap<>();
                for (PayeeOption option : payments.payees(actor, id)) names.put(option.id(), option.name());
                return names;
            }).get(row.draft().payeeId());
            if (payee == null || differs(row.payeeName(), payee)) {
                errors += addIssue(issues, row.number(), "지급대상 ID", "해당 교육에 배정된 지급대상과 이름을 확인하세요.");
            }
            if (!seen.add(duplicateKey(row.draft()))) {
                errors += addIssue(issues, row.number(), "지급사유", "같은 지급 초안이 이 파일에 이미 있습니다.");
            } else if (payee != null && payments.hasMatchingDraft(actor, row.draft())) {
                errors += addIssue(issues, row.number(), "지급사유", "같은 내용의 지급 내역이 이미 있습니다.");
            }
        }
        return new ExcelImportService.Validation(input.rowCount(), errors, issues);
    }

    private static boolean differs(String supplied, String actual) {
        return supplied != null && !supplied.equals(actual);
    }

    private static Draft duplicateKey(Draft draft) {
        var amounts = draft.amounts();
        return new Draft(draft.runId(), draft.payeeId(), draft.purpose(), draft.paymentKind(), null,
                new Amounts(amounts.baseFee(), Objects.requireNonNullElse(amounts.materialFee(), BigDecimal.ZERO),
                        null, Objects.requireNonNullElse(amounts.reimbursedAmount(), BigDecimal.ZERO)));
    }

    void create(EduUserPrincipal actor, PaymentRow row) {
        payments.create(actor, UUID.randomUUID(), row.draft());
    }

    byte[] identifiers(EduUserPrincipal actor) throws IOException {
        try (var workbook = new SXSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("지급 식별자");
            write(sheet.createRow(0), "교육 개설 ID", "지급대상 ID", "기관", "과정명", "연도", "교육분기", "지급대상",
                    "교육시작일", "교육종료일", "시간");
            sheet.createFreezePane(0, 1);
            for (int i = 0; i < 10; i++) sheet.setColumnWidth(i, (i < 2 ? 39 : 22) * 256);
            int row = 1;
            for (var run : payments.runs(actor)) {
                for (var payee : payments.payees(actor, run.id())) {
                    write(sheet.createRow(row++), run.id().toString(), payee.id().toString(), run.organizationName(),
                            run.courseName(), Integer.toString(run.businessYear()), run.seasonCode(), payee.name(),
                            Objects.toString(run.startDate(), ""), Objects.toString(run.endDate(), ""),
                            Objects.toString(run.timeSlot(), ""));
                }
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void write(Row row, String... values) {
        for (int i = 0; i < values.length; i++) row.createCell(i).setCellValue(values[i]);
    }

    record PaymentRow(int number, Draft draft, Integer year, String season, String organization, String payeeName) {}
}
