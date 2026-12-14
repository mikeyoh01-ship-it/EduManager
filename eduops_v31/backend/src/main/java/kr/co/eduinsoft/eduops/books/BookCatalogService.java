package kr.co.eduinsoft.eduops.books;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.*;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookCatalogMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
public class BookCatalogService {
    public enum Kind { BOOK, SUPPLIER }
    public record Change(@NotBlank @Size(max = 200) String name, @Size(max = 80) String edition,
            @Size(max = 32) String isbn, @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal listPrice,
            @Size(max = 200) String contact, @NotNull Boolean active, @PositiveOrZero Long version) {
        @Override public String toString() { return "Change[REDACTED]"; }
    }
    public record Entry(UUID id, String name, String edition, String isbn,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal listPrice, String contact,
            boolean active, long version) {
        @Override public String toString() { return "Entry[" + id + "]"; }
    }
    public record Page(List<Entry> rows, long totalCount) {}
    private final BookCatalogMapper mapper;
    private final AuditService audit;

    public BookCatalogService(BookCatalogMapper mapper, AuditService audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(EduUserPrincipal actor, Kind kind, String keyword, int page, Boolean active) {
        requireRead(actor);
        if (page < 1 || keyword.length() > 200) throw invalid("검색 조건을 확인하세요.");
        String search = keyword.strip();
        boolean book = kind == Kind.BOOK;
        return new Page(mapper.list(book, search, active, (page - 1L) * 20), mapper.count(book, search, active));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(EduUserPrincipal actor, Kind kind, UUID id, Change input) {
        requireRead(actor);
        boolean book = kind == Kind.BOOK;
        boolean create = input.version() == null;
        if (create && !input.active()) throw invalid("새 항목은 활성 상태로 등록하세요.");
        if (book ? input.contact() != null :
                input.isbn() != null || input.edition() != null || input.listPrice() != null)
            throw invalid("선택한 기준정보에 맞는 항목만 입력하세요.");
        String name = clean(input.name());
        if (name == null) throw invalid("이름을 입력하세요.");
        var value = new Change(name, clean(input.edition()), normalizeIsbn(input.isbn()), input.listPrice(),
                clean(input.contact()), input.active(), input.version());
        // Serialize duplicate checks without imposing a new uniqueness constraint on imported rows.
        mapper.lockCatalog(kind.name());
        Entry prior = mapper.find(book, id);
        if (create && prior != null && prior.version() == 0 && prior.active() &&
                value.name().equals(prior.name()) && Objects.equals(value.edition(), prior.edition()) &&
                Objects.equals(value.isbn(), prior.isbn()) && Objects.equals(value.listPrice(), prior.listPrice()) &&
                Objects.equals(value.contact(), prior.contact())) return;
        if (create ? prior != null : prior == null || prior.version() != input.version()) throw stale();
        if (value.active() && mapper.duplicate(book, id, value))
            throw new BusinessException(HttpStatus.CONFLICT, "CATALOG_DUPLICATE", book
                    ? "같은 ISBN 또는 동일한 도서명·판본의 활성 항목을 확인하세요." : "같은 이름의 활성 공급처가 있습니다.");
        int changed = create ? mapper.insert(book, id, value, actor.getId()) : mapper.update(book, id, value, actor.getId());
        if (changed != 1) throw stale();
        audit.record(actor.getId(), actor.getLoginId(), kind + (create ? "_CREATE" : "_UPDATE"), kind.name(),
                id.toString(), "SUCCESS", Map.of("active", value.active(), "version", create ? 0L : value.version() + 1));
    }

    private static void requireRead(EduUserPrincipal actor) {
        if (!actor.hasPermission("BOOK_ORDER", "READ")) throw new AccessDeniedException("Missing BOOK_ORDER:READ");
    }

    private static String clean(String text) {
        if (text == null || text.isBlank()) return null;
        if (text.chars().anyMatch(Character::isISOControl)) throw invalid("제어 문자는 사용할 수 없습니다.");
        return text.strip();
    }

    private static String normalizeIsbn(String raw) {
        String isbn = clean(raw);
        if (isbn == null) return null;
        isbn = isbn.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        boolean ten = isbn.matches("[0-9]{9}[0-9X]");
        if (!ten && !isbn.matches("97[89][0-9]{10}")) throw invalid("ISBN 10자리 또는 13자리를 확인하세요.");
        int sum = 0;
        for (int i = 0; i < isbn.length(); i++) {
            int digit = isbn.charAt(i) == 'X' ? 10 : isbn.charAt(i) - '0';
            sum += digit * (ten ? 10 - i : i % 2 == 0 ? 1 : 3);
        }
        if (sum % (ten ? 11 : 10) != 0) throw invalid("ISBN 검증 숫자가 일치하지 않습니다.");
        return isbn;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_CATALOG", message);
    }

    private static BusinessException stale() {
        return new BusinessException(HttpStatus.CONFLICT, "CATALOG_STALE", "기준정보가 변경되었습니다. 다시 조회하세요.");
    }
}
