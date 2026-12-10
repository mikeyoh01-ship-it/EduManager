package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.books.BookOrderCreationService.Request;
import kr.co.eduinsoft.eduops.excel.ExcelBookOrders.BookRow;
import kr.co.eduinsoft.eduops.excel.ExcelPaymentDrafts.PaymentRow;
import kr.co.eduinsoft.eduops.common.integration.ClamAvScanner;
import kr.co.eduinsoft.eduops.course.service.CourseService.CourseInput;
import kr.co.eduinsoft.eduops.education.service.CourseRunService.CreateRunInput;
import kr.co.eduinsoft.eduops.education.service.CourseRunService.ImportDetails;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.CourseRevisionMatch;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.EducationIdentity;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.InstructorIdentity;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.PlatformIdentity;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportReferenceMapper.SeasonKey;
import kr.co.eduinsoft.eduops.instructor.Instructor.Profile;
import kr.co.eduinsoft.eduops.platform.PlatformContractWrite.Fields;
import kr.co.eduinsoft.eduops.platform.PlatformContractWrite.Finance;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipInputStream;

@Service
public class ExcelImportService {
    static final String UPLOAD_SHEET = "업로드";
    static final String GUIDE_SHEET = "작성안내";
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_EXPANDED_BYTES = 32 * 1024 * 1024;
    private static final int MAX_ROWS = 1000;
    private static final int MAX_ISSUES = 150;

    private final ClamAvScanner scanner;
    private final ExcelImportReferenceMapper references;
    private final ExcelBookOrders bookOrders;

    public ExcelImportService(ClamAvScanner scanner, ExcelImportReferenceMapper references) {
        this.scanner = scanner;
        this.references = references;
        this.bookOrders = new ExcelBookOrders(references);
    }

    byte[] template(ImportTemplate template) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            Sheet upload = workbook.createSheet(UPLOAD_SHEET);
            Row header = upload.createRow(0);
            var bold = workbook.createFont();
            bold.setBold(true);
            var style = workbook.createCellStyle();
            style.setFont(bold);
            for (int column = 0; column < template.headers.size(); column++) {
                Cell cell = header.createCell(column);
                cell.setCellValue(template.headers.get(column));
                cell.setCellStyle(style);
                upload.setColumnWidth(column, 18 * 256);
            }
            upload.createFreezePane(0, 1);
            Sheet guide = workbook.createSheet(GUIDE_SHEET);
            guide.setColumnWidth(0, 78 * 256);
            guide.createRow(0).createCell(0).setCellValue(template.label + " 업로드 양식");
            guide.createRow(1).createCell(0).setCellValue("업로드 시트 2행부터 입력하고 1행의 제목과 순서를 유지하세요.");
            guide.createRow(2).createCell(0).setCellValue("필수: " + String.join(", ",
                    template.headers.stream().filter(template.required::contains).toList()));
            guide.createRow(3).createCell(0).setCellValue("수식, 병합, 외부 링크 및 민감정보 열은 사용할 수 없습니다.");
            String format = switch (template) {
                case EDUCATION -> "교육시작일·종료일은 YYYY-MM-DD로, 교육분기는 동계·상반기·하계·하반기·미분류 중 하나로 입력하세요.";
                case BOOKS -> "주문일은 YYYY-MM-DD로, 부수는 양의 정수로 입력하고 등록된 공급처를 지정하세요.";
                case PLATFORM -> "계약기간은 YYYY-MM-DD ~ YYYY-MM-DD로 입력하세요.";
                case PAYMENTS -> "식별자 목록에서 같은 행의 교육 개설 ID와 지급대상 ID를 복사하세요. 지급 초안으로 등록합니다.";
                case COURSES -> "기본 강의시간은 0 이상으로, 소수 둘째 자리까지 입력하세요.";
                case INSTRUCTORS -> "보조분야는 쉼표 또는 줄바꿈으로 구분하세요. 신규 강사는 사용중으로 등록됩니다.";
            };
            if (format != null) guide.createRow(4).createCell(0).setCellValue(format);
            if (template == ImportTemplate.COURSES) {
                guide.createRow(5).createCell(0).setCellValue("신규 과정의 상태는 사용중, 검토상태는 검토대기로 등록됩니다.");
            }
            if (template == ImportTemplate.PAYMENTS) {
                guide.createRow(5).createCell(0).setCellValue("강의기간, 세무구분, 과세대상금액, 부가세, 원천징수액, 실지급액 및 지급일은 비워 주세요.");
            }
            if (template == ImportTemplate.EDUCATION) {
                guide.createRow(5).createCell(0).setCellValue("강사·운영담당 및 결과보고·정산 등 상태 열은 교육 등록 후 해당 화면에서 설정하세요.");
            }
            if (template == ImportTemplate.BOOKS) {
                guide.createRow(5).createCell(0).setCellValue("한 행을 주문 초안 한 건으로 등록합니다. 출고 열은 비워 주세요.");
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    Validation validate(ImportTemplate template, MultipartFile file) {
        return validateReferences(parse(template, scan(file))).validation();
    }

    byte[] scan(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (file.isEmpty() || file.getSize() > MAX_BYTES || filename == null
                || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw invalid("5MB 이하의 XLSX 파일을 선택해 주세요.");
        }

        byte[] content;
        try {
            content = file.getBytes();
            if (scanner.scan(new ByteArrayInputStream(content)) != ClamAvScanner.ScanResult.CLEAN) {
                throw invalid("파일 보안 검사에서 업로드가 차단되었습니다.");
            }
        } catch (IOException ex) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "EXCEL_SCAN_UNAVAILABLE",
                    "파일을 검사할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
        return content;
    }

    Validation inspect(ImportTemplate template, byte[] content) {
        return parse(template, content).validation();
    }

    ParsedWorkbook parse(ImportTemplate template, byte[] content) {
        try {
            checkArchive(content);
            try (var pkg = OPCPackage.open(new ByteArrayInputStream(content)); var workbook = new XSSFWorkbook(pkg)) {
                if (workbook.isMacroEnabled()) throw invalid("매크로가 포함된 엑셀은 사용할 수 없습니다.");
                rejectExternal(pkg.getRelationships());
                for (var part : pkg.getParts()) {
                    if (!part.isRelationshipPart()) rejectExternal(part.getRelationships());
                }
                Sheet upload = workbook.getSheet(UPLOAD_SHEET);
                if (upload == null || workbook.getNumberOfSheets() > 2
                        || (workbook.getNumberOfSheets() == 2 && workbook.getSheet(GUIDE_SHEET) == null)) {
                    throw invalid("업로드 시트와 선택적인 작성안내 시트만 사용할 수 있습니다.");
                }
                for (Sheet sheet : workbook) {
                    if (sheet.getNumMergedRegions() > 0 || sheet.getLastRowNum() > MAX_ROWS) {
                        throw invalid("병합 셀을 제거하고 데이터는 최대 1,000행으로 제한해 주세요.");
                    }
                    for (Row row : sheet) {
                        for (Cell cell : row) {
                            if (cell.getCellType() == CellType.FORMULA) {
                                throw invalid("수식이 포함된 엑셀은 사용할 수 없습니다.");
                            }
                        }
                    }
                }
                return inspectRows(template, upload);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw invalid("정상적인 XLSX 파일인지 확인해 주세요.");
        }
    }

    private static void rejectExternal(Iterable<PackageRelationship> relationships) {
        for (PackageRelationship relationship : relationships) {
            if (relationship.getTargetMode() == TargetMode.EXTERNAL) {
                throw invalid("외부 링크가 포함된 엑셀은 사용할 수 없습니다.");
            }
        }
    }

    private static void checkArchive(byte[] content) throws IOException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            Set<String> entries = new HashSet<>();
            byte[] buffer = new byte[8192];
            int expanded = 0;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (!entries.add(name) || entries.size() > 200 || name.contains("externallinks/")
                        || name.contains("/embeddings/") || name.endsWith(".bin")) {
                    throw invalid("지원하지 않는 파일 구성 또는 외부 연결이 발견되었습니다.");
                }
                int count;
                while ((count = zip.read(buffer)) != -1) {
                    expanded += count;
                    if (expanded > MAX_EXPANDED_BYTES) {
                        throw invalid("엑셀 압축을 해제한 크기가 허용 범위를 초과했습니다.");
                    }
                }
            }
            if (!entries.contains("[content_types].xml") || !entries.contains("xl/workbook.xml")) {
                throw invalid("정상적인 XLSX 파일인지 확인해 주세요.");
            }
        }
    }

    private static ParsedWorkbook inspectRows(ImportTemplate template, Sheet upload) {
        Row header = upload.getRow(0);
        if (header == null || header.getLastCellNum() != template.headers.size()) {
            throw invalid("선택한 양식의 첫 행 제목과 열 개수를 확인해 주세요.");
        }
        for (int column = 0; column < template.headers.size(); column++) {
            Cell cell = header.getCell(column);
            if (cell == null || cell.getCellType() != CellType.STRING
                    || !template.headers.get(column).equals(cell.getStringCellValue())) {
                throw invalid("선택한 양식의 첫 행 제목과 순서를 확인해 주세요.");
            }
        }

        List<Issue> issues = new ArrayList<>();
        List<ReferenceCell> referenceCells = new ArrayList<>();
        List<CourseInput> courses = new ArrayList<>();
        List<InstructorRow> instructors = new ArrayList<>();
        List<PlatformRow> platforms = new ArrayList<>();
        List<EducationRow> education = new ArrayList<>();
        List<BookRow> books = new ArrayList<>();
        List<PaymentRow> payments = new ArrayList<>();
        Set<String> courseNames = new HashSet<>();
        Set<InstructorIdentity> instructorIdentities = new HashSet<>();
        Map<List<Object>, Integer> firstRowByValues = new HashMap<>();
        int rowCount = 0;
        int errorCount = 0;
        for (Row row : upload) {
            if (row.getRowNum() == 0) continue;
            int previousErrorCount = errorCount;
            boolean hasContent = false;
            for (Cell cell : row) {
                if (!blank(cell)) {
                    hasContent = true;
                    if (cell.getColumnIndex() >= template.headers.size() || cell.getCellType() == CellType.ERROR) {
                        errorCount += addIssue(issues, row, null, "추가 열 또는 오류 셀을 확인해 주세요.");
                    }
                }
            }
            if (!hasContent) continue;
            rowCount++;
            for (int column = 0; column < template.headers.size(); column++) {
                String name = template.headers.get(column);
                Cell cell = row.getCell(column);
                if (blank(cell)) {
                    if (template.required.contains(name)) {
                        errorCount += addIssue(issues, row, name, "필수값을 입력해 주세요.");
                    }
                } else if (cell.getCellType() != CellType.ERROR) {
                    String message = ExcelImportValues.issue(template, name, cell);
                    if (message != null) {
                        errorCount += addIssue(issues, row, name, message);
                    } else if ((template != ImportTemplate.PAYMENTS && "기관".equals(name)) || "과정코드".equals(name)
                            || (template == ImportTemplate.COURSES && "과정명".equals(name))) {
                        referenceCells.add(new ReferenceCell(row.getRowNum() + 1, name, ExcelImportValues.text(cell)));
                    }
                }
            }
            if (template == ImportTemplate.EDUCATION) {
                var start = ExcelImportValues.date(row.getCell(template.headers.indexOf("교육시작일")));
                var end = ExcelImportValues.date(row.getCell(template.headers.indexOf("교육종료일")));
                if (start != null && end != null && end.isBefore(start)) {
                    errorCount += addIssue(issues, row, "교육종료일", "교육종료일은 교육시작일보다 빠를 수 없습니다.");
                }
            }
            if (errorCount == previousErrorCount) {
                List<Object> values = new ArrayList<>(template.headers.size());
                for (int column = 0; column < template.headers.size(); column++) {
                    Cell cell = row.getCell(column);
                    values.add(blank(cell) ? null : ExcelImportValues.duplicateValue(template.headers.get(column), cell));
                }
                Integer firstRow = firstRowByValues.putIfAbsent(values, row.getRowNum() + 1);
                if (firstRow != null) {
                    errorCount += addIssue(issues, row, null, "이 파일의 " + firstRow + "행과 내용이 중복됩니다.");
                } else if (template == ImportTemplate.COURSES) {
                    CourseInput course = courseInput(row);
                    if (courseNames.add(course.name())) {
                        courses.add(course);
                    } else {
                        errorCount += addIssue(issues, row, "과정명", "같은 과정명이 이 파일에 이미 있습니다.");
                    }
                } else if (template == ImportTemplate.INSTRUCTORS) {
                    var instructor = instructorRow(row);
                    if (instructorIdentities.add(instructor.identity())) {
                        instructors.add(instructor);
                    } else {
                        errorCount += addIssue(issues, row, "강사명", "강사명과 주강의가 이 파일의 다른 행과 일치합니다.");
                    }
                } else if (template == ImportTemplate.PLATFORM) {
                    platforms.add(platformRow(row));
                } else if (template == ImportTemplate.EDUCATION) {
                    education.add(educationRow(row));
                } else if (template == ImportTemplate.BOOKS) {
                    books.add(bookRow(row));
                } else if (template == ImportTemplate.PAYMENTS) {
                    payments.add(ExcelPaymentDrafts.parse(row));
                }
            }
        }
        if (rowCount == 0) errorCount += addIssue(issues, header, null, "2행부터 데이터를 입력해 주세요.");
        return new ParsedWorkbook(new Validation(rowCount, errorCount, issues), referenceCells, courses, instructors,
                platforms, education, books, payments);
    }

    private static CourseInput courseInput(Row row) {
        return new CourseInput(rowText(ImportTemplate.COURSES, row, "과정명"), rowText(ImportTemplate.COURSES, row, "분류"),
                ExcelImportValues.number(row.getCell(ImportTemplate.COURSES.headers.indexOf("기본 강의시간"))),
                rowText(ImportTemplate.COURSES, row, "기본 방식"), rowText(ImportTemplate.COURSES, row, "기본 교재"),
                rowText(ImportTemplate.COURSES, row, "교육목표"), rowText(ImportTemplate.COURSES, row, "커리큘럼"));
    }

    private static InstructorRow instructorRow(Row row) {
        var template = ImportTemplate.INSTRUCTORS;
        var profile = new Profile(rowText(template, row, "강사명"), rowText(template, row, "주강의"),
                rowText(template, row, "지역"), rowText(template, row, "학력"), null, null,
                ExcelImportValues.instructorSkills(rowText(template, row, "보조분야")));
        return new InstructorRow(row.getRowNum() + 1, profile);
    }

    private static PlatformRow platformRow(Row row) {
        var template = ImportTemplate.PLATFORM;
        int year = ExcelImportValues.number(row.getCell(template.headers.indexOf("연도"))).intValueExact();
        var period = ExcelImportValues.dateRange(row.getCell(template.headers.indexOf("계약기간")));
        var revenue = ExcelImportValues.number(row.getCell(template.headers.indexOf("매출액")));
        return new PlatformRow(row.getRowNum() + 1, rowText(template, row, "기관"), year,
                rowText(template, row, "서비스"), period, rowText(template, row, "상태"),
                new Finance(revenue, rowText(template, row, "정산"), null));
    }

    private static EducationRow educationRow(Row row) {
        var template = ImportTemplate.EDUCATION;
        var period = new SeasonKey(rowNumber(template, row, "연도").intValueExact(),
                ExcelImportValues.season(row.getCell(template.headers.indexOf("교육분기"))));
        var details = new ImportDetails(rowText(template, row, "방식"), rowText(template, row, "교재"),
                rowNumber(template, row, "매출액"), rowNumber(template, row, "강사료"), rowNumber(template, row, "교재비용"));
        BigDecimal headcount = rowNumber(template, row, "인원");
        return new EducationRow(row.getRowNum() + 1, rowText(template, row, "기관"), rowText(template, row, "과정코드"),
                rowText(template, row, "과정명"), period, ExcelImportValues.date(row.getCell(template.headers.indexOf("교육시작일"))),
                ExcelImportValues.date(row.getCell(template.headers.indexOf("교육종료일"))), rowText(template, row, "시간"),
                rowNumber(template, row, "강의시간"), headcount == null ? null : headcount.intValueExact(), details);
    }

    private static BookRow bookRow(Row row) {
        var template = ImportTemplate.BOOKS;
        return new BookRow(row.getRowNum() + 1, rowText(template, row, "기관"), rowText(template, row, "과정명"),
                rowText(template, row, "공급처"), rowNumber(template, row, "연도").intValueExact(),
                rowText(template, row, "도서명"), ExcelImportValues.date(row.getCell(template.headers.indexOf("주문일"))),
                rowNumber(template, row, "부수").intValueExact(), rowNumber(template, row, "단가"), rowText(template, row, "비고"));
    }

    static BigDecimal rowNumber(ImportTemplate template, Row row, String field) {
        Cell cell = row.getCell(template.headers.indexOf(field));
        return blank(cell) ? null : ExcelImportValues.number(cell);
    }

    static String rowText(ImportTemplate template, Row row, String field) {
        Cell cell = row.getCell(template.headers.indexOf(field));
        return blank(cell) ? null : ExcelImportValues.text(cell);
    }

    CheckedWorkbook validateReferences(ParsedWorkbook workbook) {
        Validation validation = workbook.validation();
        if (workbook.references().isEmpty() && workbook.instructors().isEmpty()) {
            return new CheckedWorkbook(validation, List.of(), List.of(), List.of());
        }
        Map<String, Set<String>> valuesByField = new HashMap<>();
        for (ReferenceCell cell : workbook.references()) {
            valuesByField.computeIfAbsent(cell.field(), field -> new HashSet<>()).add(cell.value());
        }
        Set<String> names = valuesByField.getOrDefault("기관", Set.of());
        Set<String> codes = valuesByField.getOrDefault("과정코드", Set.of());
        Set<String> courseNames = valuesByField.getOrDefault("과정명", Set.of());
        Map<String, UUID> organizations = new HashMap<>();
        Map<String, CourseRevisionMatch> courses = new HashMap<>();
        Set<String> existingCourseNames;
        Set<InstructorIdentity> existingInstructors;
        try {
            if (!names.isEmpty()) {
                for (var match : references.findUnambiguousActiveOrganizations(names)) {
                    organizations.put(match.name(), match.id());
                }
            }
            if (!codes.isEmpty()) {
                for (var course : references.findActiveCourseRevisions(codes)) courses.put(course.code(), course);
            }
            existingCourseNames = courseNames.isEmpty() ? Set.of() : references.findExistingCourseNames(courseNames);
            Set<InstructorIdentity> identities = new HashSet<>();
            for (var row : workbook.instructors()) identities.add(row.identity());
            existingInstructors = identities.isEmpty() ? Set.of() : references.findExistingInstructors(identities);
        } catch (DataAccessException ex) {
            throw referenceUnavailable();
        }
        List<Issue> issues = new ArrayList<>(validation.issues());
        int errorCount = validation.errorCount();
        for (ReferenceCell cell : workbook.references()) {
            String message = switch (cell.field()) {
                case "기관" -> organizations.containsKey(cell.value()) ? null
                        : "등록명 또는 별칭이 하나의 활성 기관과 일치해야 합니다.";
                case "과정코드" -> courses.containsKey(cell.value()) ? null
                        : "개정 정보가 등록된 활성 과정의 코드를 입력해 주세요.";
                case "과정명" -> existingCourseNames.contains(cell.value())
                        ? "기존 과정의 이름 또는 별칭과 일치합니다. 기존 과정 정보를 확인해 주세요." : null;
                default -> throw new IllegalStateException("Unexpected import reference field");
            };
            if (message == null) continue;
            errorCount++;
            if (issues.size() < MAX_ISSUES) {
                issues.add(new Issue(cell.row(), cell.field(), message));
            }
        }
        for (var row : workbook.instructors()) {
            if (!existingInstructors.contains(row.identity())) continue;
            errorCount++;
            if (issues.size() < MAX_ISSUES) {
                issues.add(new Issue(row.row(), "강사명", "기존 강사의 이름과 주강의가 일치합니다. 기존 강사 정보를 확인해 주세요."));
            }
        }
        List<Fields> platforms = new ArrayList<>();
        List<EducationInput> education = new ArrayList<>();
        List<Request> books = new ArrayList<>();
        try {
            if (!workbook.platforms().isEmpty()) {
                errorCount += checkPlatforms(workbook.platforms(), organizations, platforms, issues);
            }
            if (!workbook.education().isEmpty()) {
                errorCount += checkEducation(workbook.education(), organizations, courses, education, issues);
            }
            if (!workbook.books().isEmpty()) {
                errorCount += bookOrders.check(workbook.books(), organizations, books, issues);
            }
        } catch (DataAccessException ex) {
            throw referenceUnavailable();
        }
        return new CheckedWorkbook(new Validation(validation.rowCount(), errorCount, issues), platforms, education, books);
    }

    private int checkEducation(List<EducationRow> rows, Map<String, UUID> organizations,
                               Map<String, CourseRevisionMatch> courses, List<EducationInput> valid, List<Issue> issues) {
        Set<SeasonKey> seasons = new HashSet<>();
        Set<EducationIdentity> identities = new HashSet<>();
        for (var row : rows) {
            seasons.add(row.period());
            var course = courses.get(row.courseCode());
            UUID organization = organizations.get(row.organization());
            if (course != null && organization != null) identities.add(row.identity(organization, course));
        }
        Set<SeasonKey> existingSeasons = references.findExistingSeasons(seasons);
        Set<EducationIdentity> existingRuns = identities.isEmpty() ? Set.of() : references.findExistingEducation(identities);
        Set<EducationIdentity> accepted = new HashSet<>();
        int errorCount = 0;
        for (var row : rows) {
            var course = courses.get(row.courseCode());
            UUID organization = organizations.get(row.organization());
            if (!existingSeasons.contains(row.period())) {
                errorCount += addIssue(issues, row.row(), "교육분기", "해당 업무연도에 설정된 교육분기를 입력해 주세요.");
            } else if (course != null && organization != null) {
                var identity = row.identity(organization, course);
                if (row.courseName() != null && !row.courseName().equals(course.name())) {
                    errorCount += addIssue(issues, row.row(), "과정명", "과정코드에 연결된 최신 과정명과 일치해야 합니다.");
                } else if (existingRuns.contains(identity)) {
                    errorCount += addIssue(issues, row.row(), "과정코드", "같은 기관·과정·분기·일정의 교육이 이미 등록되어 있습니다.");
                } else if (!accepted.add(identity)) {
                    errorCount += addIssue(issues, row.row(), "과정코드", "같은 기관·과정·분기·일정이 이 파일에 이미 있습니다.");
                } else {
                    var input = new CreateRunInput(organization, course.courseId(), course.revisionId(), row.period().year(),
                            row.period().season(), row.startDate(), row.endDate(), row.timeSlot(), row.hours(), row.headcount());
                    valid.add(new EducationInput(input, row.details()));
                }
            }
        }
        return errorCount;
    }

    private int checkPlatforms(List<PlatformRow> rows, Map<String, UUID> organizations, List<Fields> valid, List<Issue> issues) {
        Set<Integer> years = new HashSet<>();
        Set<PlatformIdentity> identities = new HashSet<>();
        for (var row : rows) {
            years.add(row.businessYear());
            UUID organization = organizations.get(row.organization());
            if (organization != null) identities.add(row.identity(organization));
        }
        Set<Integer> existingYears = references.findExistingYears(years);
        Set<PlatformIdentity> existingContracts = identities.isEmpty() ? Set.of() : references.findExistingPlatforms(identities);
        Set<PlatformIdentity> accepted = new HashSet<>();
        int errorCount = 0;
        for (var row : rows) {
            UUID organization = organizations.get(row.organization());
            if (!existingYears.contains(row.businessYear())) {
                errorCount += addIssue(issues, row.row(), "연도", "등록된 업무연도를 입력해 주세요.");
            } else if (organization != null) {
                var identity = row.identity(organization);
                if (existingContracts.contains(identity)) {
                    errorCount += addIssue(issues, row.row(), "서비스", "기존 계약의 기관·연도·서비스·계약기간과 일치합니다.");
                } else if (!accepted.add(identity)) {
                    errorCount += addIssue(issues, row.row(), "서비스", "같은 기관·연도·서비스·계약기간이 이 파일에 이미 있습니다.");
                } else {
                    valid.add(new Fields(organization, row.businessYear(), null, row.serviceName(),
                            row.period().start(), row.period().end(), null, row.status(), null, null, row.finance()));
                }
            }
        }
        return errorCount;
    }

    private static BusinessException referenceUnavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "EXCEL_REFERENCE_LOOKUP_UNAVAILABLE",
                "기존 등록 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }

    private static boolean blank(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK
                || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank());
    }

    private static int addIssue(List<Issue> issues, Row row, String field, String message) {
        return addIssue(issues, row.getRowNum() + 1, field, message);
    }

    static int addIssue(List<Issue> issues, int row, String field, String message) {
        if (issues.size() < MAX_ISSUES) issues.add(new Issue(row, field, message));
        return 1;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_EXCEL_IMPORT_FILE", message);
    }

    public record Issue(int row, String field, String message) {}
    public record Validation(int rowCount, int errorCount, List<Issue> issues, UUID validationId) {
        Validation(int rowCount, int errorCount, List<Issue> issues) {
            this(rowCount, errorCount, issues, null);
        }
    }
    record ParsedWorkbook(Validation validation, List<ReferenceCell> references, List<CourseInput> courses,
                          List<InstructorRow> instructors, List<PlatformRow> platforms, List<EducationRow> education,
                          List<BookRow> books, List<PaymentRow> payments) {}
    record CheckedWorkbook(Validation validation, List<Fields> platforms, List<EducationInput> education, List<Request> books) {}
    record EducationInput(CreateRunInput run, ImportDetails details) {}
    record EducationRow(int row, String organization, String courseCode, String courseName, SeasonKey period,
                        LocalDate startDate, LocalDate endDate, String timeSlot, BigDecimal hours, Integer headcount,
                        ImportDetails details) {
        EducationIdentity identity(UUID organizationId, CourseRevisionMatch course) {
            return new EducationIdentity(organizationId, course.courseId(), period.year(), period.season(),
                    startDate, endDate, timeSlot == null ? "" : timeSlot);
        }
    }
    record InstructorRow(int row, Profile profile) {
        InstructorIdentity identity() {
            return new InstructorIdentity(profile.name(), profile.primarySkill());
        }
    }
    record PlatformRow(int row, String organization, int businessYear, String serviceName, ExcelImportValues.DateRange period,
                       String status, Finance finance) {
        PlatformIdentity identity(UUID organizationId) {
            return new PlatformIdentity(organizationId, businessYear, serviceName, period.start(), period.end());
        }
    }
    private record ReferenceCell(int row, String field, String value) {}
}
