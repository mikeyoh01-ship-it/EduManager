package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.BookOrderCreationService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.course.service.CourseService;
import kr.co.eduinsoft.eduops.education.service.CourseRunService;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportBatchMapper;
import kr.co.eduinsoft.eduops.instructor.InstructorService;
import kr.co.eduinsoft.eduops.platform.PlatformContractService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class ExcelImportBatchService {
    private static final int SCHEMA_VERSION = 1;
    private final ExcelImportService excel;
    private final ExcelImportBatchMapper batches;
    private final CourseService courses;
    private final CourseRunService education;
    private final BookOrderCreationService books;
    private final InstructorService instructors;
    private final PlatformContractService platforms;
    private final ExcelPaymentDrafts payments;
    private final AuditService audit;

    public ExcelImportBatchService(ExcelImportService excel, ExcelImportBatchMapper batches,
                                   CourseService courses, CourseRunService education, BookOrderCreationService books,
                                   InstructorService instructors,
                                   PlatformContractService platforms, ExcelPaymentDrafts payments, AuditService audit) {
        this.excel = excel;
        this.batches = batches;
        this.courses = courses;
        this.education = education;
        this.books = books;
        this.instructors = instructors;
        this.platforms = platforms;
        this.payments = payments;
        this.audit = audit;
    }

    @Transactional
    public ExcelImportService.Validation preview(ImportTemplate template, EduUserPrincipal actor, MultipartFile file) {
        var result = template.registrationResource() == null ? excel.validate(template, file) : check(template, actor, file);
        batches.recordEvent(actor.getId(), template.name(), result.errorCount() == 0 ? "VALIDATED" : "VALIDATION_FAILED",
                result.rowCount(), result.errorCount());
        return result;
    }

    private ExcelImportService.Validation check(ImportTemplate template, EduUserPrincipal actor, MultipartFile file) {
        byte[] content = excel.scan(file);
        var parsed = excel.parse(template, content);
        var checked = excel.validateReferences(parsed);
        var result = checked.validation();
        if (result.errorCount() != 0 || !template.canRegister(actor)) return result;
        String hash = hash(content);
        if (batches.alreadyRegistered(template.name(), hash)) throw duplicateFile();
        result = payments.validate(actor, result, parsed.payments());
        if (result.errorCount() != 0) return result;
        requireEducationFinance(actor, checked);
        UUID id = UUID.randomUUID();
        batches.create(id, actor.getId(), template.name(), hash, SCHEMA_VERSION);
        return new ExcelImportService.Validation(result.rowCount(), 0, result.issues(), id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt commit(ImportTemplate template, EduUserPrincipal actor, UUID validationId, MultipartFile file) {
        byte[] content = excel.scan(file);
        String hash = hash(content);
        var parsed = excel.parse(template, content);
        batches.lockImports();
        Integer registered = batches.findEligible(validationId, actor.getId(), template.name(), hash, SCHEMA_VERSION);
        if (registered == null) throw conflict("EXCEL_VALIDATION_REQUIRED", "같은 파일을 다시 사전 검증해 주세요.");
        if (registered > 0) return new Receipt(validationId, registered);
        if (batches.alreadyRegistered(template.name(), hash)) throw duplicateFile();
        var checked = excel.validateReferences(parsed);
        var result = payments.validate(actor, checked.validation(), parsed.payments());
        if (result.errorCount() != 0) {
            throw conflict("EXCEL_REVALIDATION_FAILED", "등록 전 재검증에서 오류가 발견됐습니다. 파일을 다시 검증해 주세요.");
        }
        requireEducationFinance(actor, checked);
        try {
            for (var course : parsed.courses()) {
                courses.create(actor, UUID.randomUUID(), course);
            }
            for (var instructor : parsed.instructors()) {
                instructors.create(actor, UUID.randomUUID(), instructor.profile());
            }
            for (var platform : checked.platforms()) {
                platforms.create(actor, UUID.randomUUID(), platform);
            }
            for (var run : checked.education()) {
                education.createImported(actor, UUID.randomUUID(), run.run(), run.details());
            }
            for (var order : checked.books()) {
                books.create(actor, UUID.randomUUID(), order);
            }
            for (var payment : parsed.payments()) {
                payments.create(actor, payment);
            }
            if (batches.complete(validationId, result.rowCount()) != 1) {
                throw conflict("EXCEL_IMPORT_CONFLICT", "등록 상태가 바뀌었습니다. 파일을 다시 검증해 주세요.");
            }
            batches.recordEvent(actor.getId(), template.name(), "REGISTERED", result.rowCount(), 0);
            audit.record(actor.getId(), actor.getLoginId(), "EXCEL_" + template.name() + "_COMMIT", "EXCEL_IMPORT", validationId.toString(),
                    "SUCCESS", Map.of("registeredCount", result.rowCount(), "schemaVersion", SCHEMA_VERSION));
        } catch (DataAccessException ex) {
            String code = switch (template) {
                case COURSES -> "EXCEL_COURSE_COMMIT_FAILED";
                case INSTRUCTORS -> "EXCEL_INSTRUCTOR_COMMIT_FAILED";
                default -> "EXCEL_BATCH_COMMIT_FAILED";
            };
            throw conflict(code, "일괄 등록을 취소했습니다. 파일을 검증한 뒤 다시 시도해 주세요.");
        }
        return new Receipt(validationId, result.rowCount());
    }

    private static BusinessException duplicateFile() {
        return conflict("EXCEL_FILE_ALREADY_REGISTERED", "이미 등록된 파일입니다.");
    }

    private static void requireEducationFinance(EduUserPrincipal actor, ExcelImportService.CheckedWorkbook workbook) {
        if (!actor.hasPermission("COURSE_RUN", "READ_FINANCE")
                && workbook.education().stream().anyMatch(row -> row.details().hasFinance())) {
            throw new AccessDeniedException("Missing course finance permission");
        }
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }

    private static String hash(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record Receipt(UUID validationId, int registeredCount) {}
}
