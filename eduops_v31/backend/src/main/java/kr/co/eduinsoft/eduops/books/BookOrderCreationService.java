package kr.co.eduinsoft.eduops.books;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.books.mapper.BookOrderMapper;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BookOrderCreationService {
    private static final BigDecimal AMOUNT_LIMIT = BigDecimal.TEN.pow(18);
    private final BookOrderMapper mapper;
    private final AuditService audit;
    private final ObjectMapper json;

    public BookOrderCreationService(BookOrderMapper mapper, AuditService audit, ObjectMapper json) {
        this.mapper = mapper;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Options options(EduUserPrincipal actor) {
        boolean global = hasGlobalAccess(actor);
        return new Options(mapper.organizations(actor.getId(), global), mapper.suppliers(), mapper.books(),
                mapper.years(), mapper.runs(actor.getId(), global));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(EduUserPrincipal actor, UUID key, Request request) {
        UUID actorId = actor.getId();
        boolean global = hasGlobalAccess(actor);
        String fingerprint = fingerprint(request);
        var prior = mapper.findCreation(actorId, key, global);
        if (prior != null) return replay(prior, fingerprint);

        UUID orderId = UUID.randomUUID();
        if (mapper.insertOrder(orderId, actorId, global, key, fingerprint, request) == 0) {
            prior = mapper.findCreation(actorId, key, global);
            if (prior != null) return replay(prior, fingerprint);
            throw invalidOptions();
        }
        for (Item item : request.items()) {
            validateItemAmount(item.quantity(), item.unitPrice());
        }
        if (mapper.insertItems(orderId, request.items()) != request.items().size()) throw invalidOptions();
        audit.record(actorId, actor.getLoginId(), "BOOK_ORDER_CREATE", "BOOK_ORDER", orderId.toString(), "SUCCESS",
                Map.of("organizationId", request.organizationId().toString(), "itemCount", request.items().size()));
        return new Created(orderId);
    }

    public static void validateItemAmount(int quantity, BigDecimal unitPrice) {
        if (unitPrice.multiply(BigDecimal.valueOf(quantity)).compareTo(AMOUNT_LIMIT) >= 0) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BOOK_ORDER_AMOUNT_TOO_LARGE",
                    "품목 주문액은 18자리 이하여야 합니다.");
        }
    }

    private Created replay(StoredCreation prior, String fingerprint) {
        if (prior.fingerprint().equals(fingerprint)) return new Created(prior.id());
        throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 주문 등록에 사용한 요청입니다.");
    }

    private String fingerprint(Request request) {
        try {
            byte[] bytes = json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean hasGlobalAccess(EduUserPrincipal actor) {
        return actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
    }

    private static BusinessException invalidOptions() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BOOK_ORDER_OPTIONS_INVALID",
                "기관, 과정, 연도, 공급처 및 도서의 선택을 확인하세요.");
    }

    public record Request(@NotNull UUID organizationId, UUID runId, @NotNull UUID supplierId,
            @NotNull @Min(2000) @Max(2200) Integer businessYear, @NotNull LocalDate orderDate,
            @Size(max = 2000) String note, @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Item> items) { }
    public record Item(@NotNull UUID bookId, @NotNull @Positive Integer quantity,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 0) BigDecimal unitPrice) { }
    public record Option(UUID id, String name) { }
    public record RunOption(UUID id, UUID organizationId, int businessYear, String name) { }
    public record Options(List<Option> organizations, List<Option> suppliers, List<Option> books,
            List<Integer> years, List<RunOption> runs) { }
    public record StoredCreation(UUID id, String fingerprint) { }
    public record Created(UUID id) { }
}
