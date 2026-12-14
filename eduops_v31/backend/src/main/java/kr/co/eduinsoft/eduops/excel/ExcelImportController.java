package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.excel.mapper.ExcelImportBatchMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/excel-import")
public class ExcelImportController {
    private final ExcelImportService service;
    private final ExcelImportBatchService batches;
    private final ExcelPaymentDrafts payments;

    private final ExcelImportBatchMapper history;
    private static final int PAGE_SIZE = 20;
    private static final Set<String> OUTCOMES = Set.of("VALIDATED", "VALIDATION_FAILED", "REGISTERED", "COMMIT_FAILED");

    public ExcelImportController(ExcelImportService service, ExcelImportBatchService batches, ExcelPaymentDrafts payments,
                                 ExcelImportBatchMapper history) {
        this.history = history;
        this.service = service;
        this.batches = batches;
        this.payments = payments;
    }

    public record History(List<ExcelImportBatchMapper.Event> items, boolean hasNext) {}

    @GetMapping("/history")
    @RequirePermission(resource = "EXCEL_IMPORT", action = "READ")
    public History history(@AuthenticationPrincipal EduUserPrincipal actor, @RequestParam(required = false) String template,
                           @RequestParam(required = false) String outcome, @RequestParam(defaultValue = "1") int page) {
        requireSuperAdmin(actor);
        if (template != null) resolve(template);
        if (page < 1 || (outcome != null && !OUTCOMES.contains(outcome))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_HISTORY_FILTER", "조회 조건을 확인해 주세요.");
        }
        var rows = history.history(template, outcome, PAGE_SIZE + 1, (page - 1L) * PAGE_SIZE);
        return new History(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    @GetMapping("/{type}/template")
    @RequirePermission(resource = "EXCEL_IMPORT", action = "READ")
    public ResponseEntity<byte[]> template(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable String type) throws IOException {
        requireSuperAdmin(actor);
        ImportTemplate template = resolve(type);
        return workbook(template.label + "_업로드_양식.xlsx", service.template(template));
    }

    @GetMapping("/PAYMENTS/identifiers")
    @RequirePermission(resource = "EXCEL_IMPORT", action = "READ")
    public ResponseEntity<byte[]> paymentIdentifiers(@AuthenticationPrincipal EduUserPrincipal actor) throws IOException {
        requireSuperAdmin(actor);
        if (!ImportTemplate.PAYMENTS.canRegister(actor)) throw new AccessDeniedException("Missing payment registration permission");
        return workbook("강사료_지급_식별자.xlsx", payments.identifiers(actor));
    }

    private static ResponseEntity<byte[]> workbook(String filename, byte[] content) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(content);
    }

    @PostMapping(path = "/{type}/validate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequirePermission(resource = "EXCEL_IMPORT", action = "EXECUTE")
    public ExcelImportService.Validation validate(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable String type, @RequestParam("file") MultipartFile file) {
        requireSuperAdmin(actor);
        ImportTemplate template = resolve(type);
        try {
            return batches.preview(template, actor, file);
        } catch (BusinessException ex) {
            history.recordEvent(actor.getId(), template.name(), "VALIDATION_FAILED", null, null);
            throw ex;
        }
    }

    @PostMapping(path = "/{type}/commit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequirePermission(resource = "EXCEL_IMPORT", action = "EXECUTE")
    public ExcelImportBatchService.Receipt commit(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable String type,
            @RequestParam("validationId") UUID validationId, @RequestParam("file") MultipartFile file) {
        requireSuperAdmin(actor);
        ImportTemplate template = resolve(type);
        String resource = template.registrationResource();
        if (resource == null) throw new BusinessException(HttpStatus.NOT_FOUND, "EXCEL_COMMIT_UNAVAILABLE", "일괄 등록을 지원하지 않는 양식입니다.");
        if (!template.canRegister(actor)) throw new AccessDeniedException("Missing import registration permission");
        try {
            return batches.commit(template, actor, validationId, file);
        } catch (BusinessException ex) {
            // The registration transaction has already rolled back.
            history.recordEvent(actor.getId(), template.name(), "COMMIT_FAILED", null, null);
            throw ex;
        }
    }

    private static ImportTemplate resolve(String type) {
        try {
            return ImportTemplate.valueOf(type);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "EXCEL_TEMPLATE_NOT_FOUND", "업로드 양식을 찾을 수 없습니다.");
        }
    }

    private static void requireSuperAdmin(EduUserPrincipal actor) {
        if (!actor.hasRole("SUPER_ADMIN")) throw new AccessDeniedException("Missing role SUPER_ADMIN");
    }
}
