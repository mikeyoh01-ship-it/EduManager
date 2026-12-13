package kr.co.eduinsoft.eduops.attachment;

import kr.co.eduinsoft.eduops.attachment.mapper.AttachmentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/attachments")
public class AttachmentController {
    private final AttachmentService service;

    public AttachmentController(AttachmentService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "ATTACHMENT", action = "READ")
    public List<AttachmentMapper.Summary> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam UUID courseRunId) {
        return service.list(actor, courseRunId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "ATTACHMENT", action = "CREATE")
    public void upload(@AuthenticationPrincipal EduUserPrincipal actor, @RequestParam UUID courseRunId,
            @RequestHeader("Idempotency-Key") UUID id, @RequestParam MultipartFile file) {
        service.upload(actor, courseRunId, id, file);
    }

    @GetMapping("/{id}/download")
    @RequirePermission(resource = "ATTACHMENT", action = "DOWNLOAD")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id) {
        var result = service.download(actor, id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(result.name(), StandardCharsets.UTF_8).build().toString())
                .body(result.content());
    }
}
