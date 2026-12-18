package kr.co.eduinsoft.eduops.preference.service;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.preference.domain.UserListPreferenceRecord;
import kr.co.eduinsoft.eduops.preference.mapper.UserListPreferenceMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PreferenceService {

    private static final Set<Integer> ALLOWED_PAGE_SIZES = Set.of(0, 20, 30, 50, 100);
    private static final Set<String> ALLOWED_MENUS = Set.of(
            "dashboard", "course-runs", "book-orders", "instructors",
            "platform-contracts", "platform-products", "instructor-payments", "tasks",
            "organization-history", "admin-courses", "admin-users", "admin-audit"
    );

    private static final Map<String, Set<String>> FINANCE_ONLY_COLUMNS = Map.of(
            "course-runs", Set.of("revenue", "contractedInstructorFee", "plannedBookCost", "invoiceStatus", "settlementStatus", "settlementDelayed", "instructorPaymentStatus"),
            "book-orders", Set.of("unitPrice", "amount"),
            "platform-contracts", Set.of("revenue", "invoiceStatus", "settlementStatus"),
            "instructor-payments", Set.of("baseFee", "materialFee", "otherAmount", "reimbursedAmount", "withholdingBase", "vatAmount", "incomeTax", "localTax", "netExpected", "sourceNet", "actualPaid", "withholdingTax", "paidDate")
    );

    private final UserListPreferenceMapper mapper;
    private final ObjectMapper objectMapper;

    public PreferenceService(UserListPreferenceMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public PreferenceDto getPreference(EduUserPrincipal principal, String menuKey, String historyType) {
        validateMenuKey(menuKey);
        String normalizedHistory = historyType == null ? "" : historyType.trim();
        UserListPreferenceRecord record = mapper.find(principal.getId(), menuKey, normalizedHistory);
        if (record == null) {
            return new PreferenceDto(menuKey, normalizedHistory, List.of(), 20);
        }
        List<String> cols = parseColumns(record.visibleColumns());
        List<String> filtered = filterPermittedColumns(principal, menuKey, cols);
        return new PreferenceDto(menuKey, normalizedHistory, filtered, record.pageSize());
    }

    @Transactional
    public PreferenceDto savePreference(EduUserPrincipal principal, String menuKey, String historyType, List<String> visibleColumns, int pageSize) {
        validateMenuKey(menuKey);
        if (!ALLOWED_PAGE_SIZES.contains(pageSize)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PAGE_SIZE", "허용되지 않은 페이지 크기입니다.");
        }
        String normalizedHistory = historyType == null ? "" : historyType.trim();
        List<String> sanitized = filterPermittedColumns(principal, menuKey, visibleColumns == null ? List.of() : visibleColumns);
        String json = objectMapper.writeValueAsString(sanitized);
        mapper.upsert(principal.getId(), menuKey, normalizedHistory, json, pageSize);
        return new PreferenceDto(menuKey, normalizedHistory, sanitized, pageSize);
    }

    private static void validateMenuKey(String menuKey) {
        if (menuKey == null || !ALLOWED_MENUS.contains(menuKey)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_MENU_KEY", "허용되지 않은 메뉴 설정 키입니다.");
        }
    }

    private List<String> parseColumns(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json, new TypeReference<>() {});
    }

    private static List<String> filterPermittedColumns(EduUserPrincipal principal, String menuKey, List<String> columns) {
        Set<String> restricted = FINANCE_ONLY_COLUMNS.getOrDefault(menuKey, Set.of());
        String resource = switch (menuKey) {
            case "course-runs" -> "COURSE_RUN";
            case "book-orders" -> "BOOK_ORDER";
            case "platform-contracts" -> "PLATFORM_CONTRACT";
            case "platform-products" -> "PLATFORM_PRODUCT";
            case "instructor-payments" -> "INSTRUCTOR_PAYMENT";
            default -> "";
        };
        boolean canSeeFinance = resource.isEmpty() || principal.hasPermission(resource, "READ_FINANCE");
        return columns.stream()
                .filter(c -> c != null && !c.isBlank() && c.length() <= 64)
                .filter(c -> !"instructorNames".equals(c) || principal.hasPermission("INSTRUCTOR", "READ"))
                .filter(c -> canSeeFinance || !restricted.contains(c))
                .distinct()
                .toList();
    }

    public record PreferenceDto(
            String menuKey,
            String historyType,
            List<String> visibleColumns,
            int pageSize
    ) {
    }
}
