package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.integration.ClamAvScanner;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExcelImportServiceTest {
    private final ClamAvScanner scanner = mock(ClamAvScanner.class);
    private final ExcelImportService service = new ExcelImportService(scanner, mock(ExcelImportReferenceMapper.class));

    @Test
    void templatesMatchAllSixSchemas() throws IOException {
        for (ImportTemplate type : ImportTemplate.values()) {
            var result = service.inspect(type, service.template(type));
            assertThat(result.rowCount()).isZero();
            assertThat(result.issues()).singleElement().satisfies(issue -> assertThat(issue.row()).isEqualTo(1));
        }
    }

    @Test
    void validatesRequiredFieldsAndRejectsFormulasAndExtraColumns() throws IOException {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.template(ImportTemplate.INSTRUCTORS)))) {
            var sheet = workbook.getSheet(ExcelImportService.UPLOAD_SHEET);
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("가상 강사");
            assertThat(service.inspect(ImportTemplate.INSTRUCTORS, bytes(workbook)).issues())
                    .singleElement().satisfies(issue -> assertThat(issue.field()).isEqualTo("주강의"));
            row.createCell(1).setCellValue("가상 강의");
            assertThat(service.inspect(ImportTemplate.INSTRUCTORS, bytes(workbook)).errorCount()).isZero();
            row.createCell(6).setCellValue("가상 추가 열");
            assertThat(service.inspect(ImportTemplate.INSTRUCTORS, bytes(workbook)).errorCount()).isEqualTo(1);
            row.getCell(1).setCellFormula("1+1");
            assertThatThrownBy(() -> service.inspect(ImportTemplate.INSTRUCTORS, bytes(workbook)))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("수식");
        }
    }

    @Test
    void validatesEducationDatesAndOrderForExcelAndTextDates() throws IOException {
        var type = ImportTemplate.EDUCATION;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.template(type)))) {
            var row = workbook.getSheet(ExcelImportService.UPLOAD_SHEET).createRow(1);
            for (String field : type.required) row.createCell(type.headers.indexOf(field));
            row.getCell(type.headers.indexOf("연도")).setCellValue(2027);
            row.getCell(type.headers.indexOf("교육분기")).setCellValue("동계");
            row.getCell(type.headers.indexOf("기관")).setCellValue("가상 기관");
            row.getCell(type.headers.indexOf("과정코드")).setCellValue("CRS-0001");
            var start = row.getCell(type.headers.indexOf("교육시작일"));
            var dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("yyyy-mm-dd"));
            start.setCellStyle(dateStyle);
            start.setCellValue(java.time.LocalDate.of(2027, 1, 4));
            var end = row.getCell(type.headers.indexOf("교육종료일"));
            end.setCellValue("2027. 1. 8.");
            assertThat(service.inspect(type, bytes(workbook)).issues()).isEmpty();
            end.setCellValue("2027-01-03");
            assertThat(service.inspect(type, bytes(workbook)).issues()).singleElement()
                    .satisfies(issue -> assertThat(issue.message()).contains("빠를 수 없습니다"));
            end.setCellValue("2027-02-29");
            assertThat(service.inspect(type, bytes(workbook)).issues()).singleElement()
                    .satisfies(issue -> assertThat(issue.field()).isEqualTo("교육종료일"));
        }
    }

    @Test
    void requiresPaymentIdentifiersAndRejectsPaidOrCalculatedValues() throws IOException {
        var type = ImportTemplate.PAYMENTS;
        var values = java.util.Map.ofEntries(
                java.util.Map.entry("연도", "2027"), java.util.Map.entry("교육분기", "WINTER"),
                java.util.Map.entry("기관", "가상 기관"), java.util.Map.entry("지급사유", "가상 강의"),
                java.util.Map.entry("지급대상", "가상 강사"), java.util.Map.entry("기본금액", "100,000"),
                java.util.Map.entry("교육 개설 ID", "10000000-0000-0000-0000-000000000001"),
                java.util.Map.entry("지급대상 ID", "20000000-0000-0000-0000-000000000001"));
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.template(type)))) {
            var row = workbook.getSheet(ExcelImportService.UPLOAD_SHEET).createRow(1);
            values.forEach((field, value) -> row.createCell(type.headers.indexOf(field)).setCellValue(value));
            assertThat(service.inspect(type, bytes(workbook)).issues()).isEmpty();
            row.createCell(type.headers.indexOf("상태")).setCellValue("지급 완료");
            row.getCell(type.headers.indexOf("기본금액")).setCellValue("10,00");
            row.createCell(type.headers.indexOf("실지급액")).setCellValue("96,699.9877");
            row.getCell(type.headers.indexOf("지급대상 ID")).setCellValue("1-1-1-1-1");
            assertThat(service.inspect(type, bytes(workbook)).issues()).extracting(ExcelImportService.Issue::field)
                    .containsExactlyInAnyOrder("상태", "기본금액", "실지급액", "지급대상 ID");
        }
    }

    @Test
    void detectsDuplicateBookRowsWithEquivalentCellFormats() throws IOException {
        var type = ImportTemplate.BOOKS;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.template(type)))) {
            var sheet = workbook.getSheet(ExcelImportService.UPLOAD_SHEET);
            for (int index = 1; index <= 3; index++) {
                var row = sheet.createRow(index);
                row.createCell(0).setCellValue(2027);
                row.createCell(2).setCellValue(index == 2 ? " 가상 기관 " : "가상 기관");
                row.createCell(3).setCellValue("가상 교재");
                row.createCell(4).setCellValue(index == 3 ? 11 : 10);
                row.createCell(5).setCellValue(index == 2 ? "2027. 1. 2." : "2027-01-02");
                var price = row.createCell(7);
                if (index == 2) price.setCellValue("10,000");
                else price.setCellValue(10000);
            }
            assertThat(service.inspect(type, bytes(workbook)).issues()).singleElement().satisfies(issue -> {
                assertThat(issue.row()).isEqualTo(3);
                assertThat(issue.field()).isNull();
                assertThat(issue.message()).contains("2행").doesNotContain("가상 기관", "가상 교재", "10000");
            });
        }
    }

    @Test
    void requiresASuccessfulMalwareScanBeforeParsing() throws IOException {
        var file = new MockMultipartFile("file", "template.xlsx", "application/octet-stream",
                service.template(ImportTemplate.COURSES));
        when(scanner.scan(any())).thenThrow(new IOException("unavailable"));
        assertThatThrownBy(() -> service.validate(ImportTemplate.COURSES, file))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo("EXCEL_SCAN_UNAVAILABLE"));
    }

    private static byte[] bytes(XSSFWorkbook workbook) throws IOException {
        try (var output = new ByteArrayOutputStream()) {
            workbook.write(output);
            return output.toByteArray();
        }
    }
}
