package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.books.BookOrderCreationService;
import kr.co.eduinsoft.eduops.books.BookOrderCreationService.Item;
import kr.co.eduinsoft.eduops.books.BookOrderCreationService.Request;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.BookCandidate;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.BookLineKey;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.BookRunKey;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.OrganizationMatch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static kr.co.eduinsoft.eduops.excel.ExcelImportService.addIssue;

final class ExcelBookOrders {
    private final ExcelImportReferenceMapper references;

    ExcelBookOrders(ExcelImportReferenceMapper references) {
        this.references = references;
    }

    int check(List<BookRow> rows, Map<String, UUID> organizations, List<Request> valid,
              List<ExcelImportService.Issue> issues) {
        Set<String> titles = new HashSet<>();
        Set<String> suppliers = new HashSet<>();
        Set<Integer> years = new HashSet<>();
        Set<BookRunKey> runNames = new HashSet<>();
        for (BookRow row : rows) {
            titles.add(row.title());
            if (row.supplier() != null) suppliers.add(row.supplier());
            years.add(row.year());
            UUID organization = organizations.get(row.organization());
            if (organization != null && row.courseName() != null) runNames.add(row.runKey(organization));
        }
        Map<String, UUID> books = index(references.findBookTitles(titles));
        Map<String, UUID> supplierIds = suppliers.isEmpty() ? Map.of() : index(references.findBookSuppliers(suppliers));
        Set<Integer> existingYears = references.findExistingYears(years);
        Map<BookRunKey, UUID> runs = new HashMap<>();
        if (!runNames.isEmpty()) {
            for (var run : references.findBookRuns(runNames)) {
                runs.put(new BookRunKey(run.organizationId(), run.businessYear(), run.name()), run.id());
            }
        }

        int count = 0;
        Set<BookLineKey> seen = new HashSet<>();
        List<BookCandidate> candidates = new ArrayList<>();
        Map<Integer, String> notes = new HashMap<>();
        for (BookRow row : rows) {
            UUID organization = organizations.get(row.organization());
            UUID book = books.get(row.title());
            UUID supplier = row.supplier() == null ? null : supplierIds.get(row.supplier());
            UUID run = organization == null || row.courseName() == null ? null : runs.get(row.runKey(organization));
            int previous = count;
            if (book == null) count += addIssue(issues, row.row(), "도서명", "하나의 활성 도서와 일치하는 이름을 입력해 주세요.");
            if (supplier == null) count += addIssue(issues, row.row(), "공급처", "하나의 활성 공급처와 일치하는 이름을 입력해 주세요.");
            if (!existingYears.contains(row.year())) count += addIssue(issues, row.row(), "연도", "등록된 업무연도를 입력해 주세요.");
            if (organization != null && row.courseName() != null && run == null) {
                count += addIssue(issues, row.row(), "과정명", "같은 기관·업무연도의 교육 한 건과 일치하는 이름을 입력해 주세요.");
            }
            try {
                BookOrderCreationService.validateItemAmount(row.quantity(), row.unitPrice());
            } catch (BusinessException ex) {
                count += addIssue(issues, row.row(), "단가", ex.getMessage());
            }
            if (organization == null || count != previous) continue;
            var key = new BookLineKey(organization, supplier, run, row.year(), row.orderDate(), book, row.quantity(), row.unitPrice());
            if (!seen.add(key)) {
                count += addIssue(issues, row.row(), "도서명", "같은 교재 주문 품목이 이 파일에 이미 있습니다.");
                continue;
            }
            candidates.add(new BookCandidate(row.row(), key));
            notes.put(row.row(), row.note());
        }
        Set<Integer> existing = candidates.isEmpty() ? Set.of() : references.findExistingBookRows(candidates);
        for (var candidate : candidates) {
            if (existing.contains(candidate.row())) {
                count += addIssue(issues, candidate.row(), "도서명", "같은 교재 주문 품목이 이미 등록되어 있습니다.");
            } else {
                var key = candidate.key();
                valid.add(new Request(key.organizationId(), key.runId(), key.supplierId(), key.businessYear(), key.orderDate(),
                        notes.get(candidate.row()), List.of(new Item(key.bookId(), key.quantity(), key.unitPrice()))));
            }
        }
        return count;
    }

    private static Map<String, UUID> index(List<OrganizationMatch> matches) {
        Map<String, UUID> byName = new HashMap<>();
        for (var match : matches) byName.put(match.name(), match.id());
        return byName;
    }

    record BookRow(int row, String organization, String courseName, String supplier, int year, String title,
                   LocalDate orderDate, int quantity, BigDecimal unitPrice, String note) {
        BookRunKey runKey(UUID organizationId) {
            return new BookRunKey(organizationId, year, courseName);
        }
    }
}
