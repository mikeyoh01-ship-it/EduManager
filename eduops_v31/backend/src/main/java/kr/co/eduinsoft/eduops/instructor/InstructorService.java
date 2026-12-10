package kr.co.eduinsoft.eduops.instructor;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.instructor.Instructor.Contact;
import kr.co.eduinsoft.eduops.instructor.Instructor.Profile;
import kr.co.eduinsoft.eduops.instructor.Instructor.ScheduleRow;
import kr.co.eduinsoft.eduops.instructor.mapper.InstructorMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class InstructorService {
    private static final int SCHEDULE_PAGE_SIZE = 20;
    private final InstructorMapper mapper;
    private final EduOpsProperties properties;
    private final AuditService audit;
    private final ObjectMapper json;

    public InstructorService(InstructorMapper mapper, EduOpsProperties properties, AuditService audit, ObjectMapper json) {
        this.mapper = mapper;
        this.properties = properties;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<Instructor> search(String keyword, Boolean active, int page, int size, String sort) {
        int maxRows = properties.getGrid().getMaxFullRows();
        int limit = switch (size) {
            case 0 -> maxRows;
            case 20, 30, 50, 100 -> size;
            default -> 20;
        };
        int effectivePage = size == 0 ? 1 : Math.max(page, 1);
        var filter = new InstructorMapper.Filter(keyword.strip(), active);
        long count = mapper.count(filter);
        if (size == 0 && count > maxRows) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "FULL_QUERY_LIMIT_EXCEEDED",
                    "전체 조회 상한(" + maxRows + "행)을 초과했습니다. 페이지를 나누어 조회해 주세요.");
        }
        var rows = mapper.findPage(filter, "name,desc".equals(sort), limit, (long) (effectivePage - 1) * limit);
        return new ApiPageResponse<>(rows, count, Map.of(), Map.of(), effectivePage, size == 0 ? 0 : limit,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<ScheduleRow> schedule(EduUserPrincipal actor, UUID instructorId, int page) {
        if (!actor.hasPermission("COURSE_RUN", "READ")) {
            throw new AccessDeniedException("Missing permission COURSE_RUN:READ");
        }
        boolean globalAccess = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        int effectivePage = Math.max(1, page);
        long offset = (long) (effectivePage - 1) * SCHEDULE_PAGE_SIZE;
        long count = mapper.countSchedule(instructorId, actor.getId(), globalAccess);
        var rows = mapper.findSchedule(instructorId, actor.getId(), globalAccess, SCHEDULE_PAGE_SIZE, offset);
        return new ApiPageResponse<>(rows, count, Map.of(), Map.of(), effectivePage, SCHEDULE_PAGE_SIZE,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    @Transactional
    public Contact contact(EduUserPrincipal actor, UUID id) {
        requireInstructorPermission(actor, false);
        Contact contact = mapper.findContact(id);
        if (contact == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "INSTRUCTOR_NOT_FOUND", "강사를 찾을 수 없습니다.");
        }
        record(actor, id, "INSTRUCTOR_CONTACT_READ", contact.version());
        return contact;
    }

    @Transactional
    public void updateContact(EduUserPrincipal actor, UUID id, long version, String phone, String email) {
        requireInstructorPermission(actor, true);
        if (mapper.updateContact(id, version, actor.getId(), optionalContactValue(phone), optionalContactValue(email)) == 0) {
            throw updateConflict();
        }
        record(actor, id, "INSTRUCTOR_CONTACT_UPDATE", version + 1);
    }

    private static void requireInstructorPermission(EduUserPrincipal actor, boolean update) {
        if (!actor.hasPermission("INSTRUCTOR", "READ") || (update && !actor.hasPermission("INSTRUCTOR", "UPDATE"))) {
            throw new AccessDeniedException("Missing instructor access permission");
        }
    }

    private static String optionalContactValue(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Instructor.PayeeLinks payeeLinks(EduUserPrincipal actor, UUID id, String keyword) {
        requireInstructorPermission(actor, false);
        Long version = mapper.findVersion(id);
        if (version == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "INSTRUCTOR_NOT_FOUND", "강사를 찾을 수 없습니다.");
        }
        String term = keyword.strip();
        return new Instructor.PayeeLinks(version, mapper.linkedPayees(id),
                term.length() < 2 ? List.of() : mapper.searchUnlinkedPayees(term));
    }

    @Transactional
    public void setPayeeLink(EduUserPrincipal actor, UUID id, UUID payeeId, long version, boolean linked) {
        requireInstructorPermission(actor, true);
        if (mapper.advanceVersion(id, version, actor.getId()) == 0) {
            throw updateConflict();
        }
        if (mapper.setPayeeLink(id, payeeId, linked) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_PAYEE_LINK_CONFLICT",
                    "지급대상의 연결 상태가 변경되었거나 현재 연결할 수 없습니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), linked ? "INSTRUCTOR_PAYEE_LINK" : "INSTRUCTOR_PAYEE_UNLINK",
                "INSTRUCTOR", id.toString(), "SUCCESS", Map.of("payeeId", payeeId.toString(), "version", version + 1));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID create(EduUserPrincipal actor, UUID key, Profile profile) {
        Profile normalized = profile.normalized();
        String hash = fingerprint(normalized);
        UUID id = UUID.randomUUID();
        if (mapper.insert(id, actor.getId(), key, hash, normalized) == 0) {
            UUID original = mapper.findCreation(actor.getId(), key, hash);
            if (original == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                        "이미 다른 등록 요청에 사용된 키입니다.");
            }
            return original;
        }
        saveSkills(id, normalized);
        record(actor, id, "INSTRUCTOR_CREATE", 0);
        return id;
    }

    @Transactional
    public void update(EduUserPrincipal actor, UUID id, long version, Profile profile, boolean active) {
        Profile normalized = profile.normalized();
        if (mapper.update(id, version, actor.getId(), normalized, active) == 0) {
            throw updateConflict();
        }
        mapper.deleteSkills(id);
        saveSkills(id, normalized);
        record(actor, id, "INSTRUCTOR_UPDATE", version + 1);
    }

    private static BusinessException updateConflict() {
        return new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_UPDATE_CONFLICT",
                "강사 정보가 변경되었습니다. 목록을 새로고침하고 다시 시도해 주세요.");
    }

    private void saveSkills(UUID id, Profile profile) {
        if (!profile.skills().isEmpty()) {
            mapper.insertSkills(id, profile.skills());
        }
    }

    private void record(EduUserPrincipal actor, UUID id, String action, long version) {
        audit.record(actor.getId(), actor.getLoginId(), action, "INSTRUCTOR", id.toString(),
                "SUCCESS", Map.of("version", version));
    }

    private String fingerprint(Profile profile) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(profile)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
