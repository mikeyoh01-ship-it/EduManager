package kr.co.eduinsoft.eduops.instructor;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.instructor.Instructor.Profile;
import kr.co.eduinsoft.eduops.instructor.Instructor.Contact;
import kr.co.eduinsoft.eduops.instructor.Instructor.ScheduleRow;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/instructors")
public class InstructorController {
    private final InstructorService service;

    private final GridCsvService csv;

    public InstructorController(InstructorService service, GridCsvService csv) {
        this.csv = csv;
        this.service = service;
    }

    @GetMapping("/export")
    @RequirePermission(resource = "INSTRUCTOR", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "name,asc") String sort,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(actor, GridReport.INSTRUCTOR, null,
                columns, response, (page, size) -> list(keyword, active, page, size, sort));
    }

    @GetMapping
    @RequirePermission(resource = "INSTRUCTOR", action = "READ")
    public ApiPageResponse<Instructor> list(@RequestParam(defaultValue = "") String keyword,
                                            @RequestParam(required = false) Boolean active,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(defaultValue = "name,asc") String sort) {
        if (keyword.length() > 200) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_KEYWORD_TOO_LONG",
                    "강사 검색어는 200자까지 입력할 수 있습니다.");
        }
        return service.search(keyword, active, page, size, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "INSTRUCTOR", action = "CREATE")
    public Created create(@AuthenticationPrincipal EduUserPrincipal actor,
                          @RequestHeader(value = "Idempotency-Key", defaultValue = "") String key,
                          @Valid @RequestBody Profile profile) {
        UUID parsedKey;
        try {
            parsedKey = UUID.fromString(key);
            if (!parsedKey.toString().equalsIgnoreCase(key)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key 헤더에 UUID를 입력해 주세요.");
        }
        return new Created(service.create(actor, parsedKey, profile));
    }

    @GetMapping("/{id}/schedule")
    @RequirePermission(resource = "INSTRUCTOR", action = "READ")
    public ApiPageResponse<ScheduleRow> schedule(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                                                @RequestParam(defaultValue = "1") int page) {
        return service.schedule(actor, id, page);
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "INSTRUCTOR", action = "UPDATE")
    public void update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                       @Valid @RequestBody Update request) {
        service.update(actor, id, request.version(), request.profile(), request.active());
    }

    @GetMapping("/{id}/contact")
    @RequirePermission(resource = "INSTRUCTOR", action = "READ_CONTACT")
    public Contact contact(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id) {
        return service.contact(actor, id);
    }

    @PatchMapping("/{id}/contact")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "INSTRUCTOR", action = "READ_CONTACT")
    public void updateContact(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                              @Valid @RequestBody ContactUpdate request) {
        service.updateContact(actor, id, request.version(), request.phone(), request.email());
    }

    public record Created(UUID id) {}

    public record Update(@NotNull @PositiveOrZero Long version, @NotNull Boolean active,
                         @NotNull @Valid Profile profile) {}

    public record ContactUpdate(@NotNull @PositiveOrZero Long version,
                                @Size(max = 50) @Pattern(regexp = "[0-9+(). /#-]*") String phone,
                                @Size(max = 254) @Email String email) {}

    @GetMapping("/{id}/payees")
    @RequirePermission(resource = "INSTRUCTOR", action = "MANAGE_PAYEE")
    public Instructor.PayeeLinks payeeLinks(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                                            @RequestParam(defaultValue = "") String keyword) {
        if (keyword.length() > 200) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_KEYWORD_TOO_LONG",
                    "검색어는 200자까지 입력할 수 있습니다.");
        }
        return service.payeeLinks(actor, id, keyword);
    }

    @PatchMapping("/{id}/payees/{payeeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "INSTRUCTOR", action = "MANAGE_PAYEE")
    public void setPayeeLink(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                             @PathVariable UUID payeeId, @Valid @RequestBody PayeeLinkUpdate request) {
        service.setPayeeLink(actor, id, payeeId, request.version(), request.linked());
    }

    public record PayeeLinkUpdate(@NotNull @PositiveOrZero Long version, @NotNull Boolean linked) {}
}
