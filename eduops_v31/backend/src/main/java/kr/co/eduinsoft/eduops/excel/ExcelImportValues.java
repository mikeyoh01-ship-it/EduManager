package kr.co.eduinsoft.eduops.excel;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.NumberToTextConverter;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ExcelImportValues {
    private static final Pattern NUMBER = Pattern.compile("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})++)(?:\\.[0-9]+)?");
    private static final Pattern DATE = Pattern.compile("([0-9]{4})\\s*([-./])\\s*([0-9]{1,2})\\s*\\2\\s*([0-9]{1,2})");
    private static final Pattern RANGE_SEPARATOR = Pattern.compile("\\s*[~～–—]\\s*|\\s+-\\s+");
    private static final Map<String, String> SEASON_LABELS = Map.of(
            "동계", "WINTER", "상반기", "FIRST_HALF", "하계", "SUMMER",
            "하반기", "SECOND_HALF", "미분류", "UNCLASSIFIED");

    private ExcelImportValues() {}

    static String issue(ImportTemplate template, String field, Cell cell) {
        if (template == ImportTemplate.PAYMENTS) {
            String paymentIssue = switch (field) {
                case "교육 개설 ID", "지급대상 ID" -> text(cell).matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                        ? null : "식별자 목록의 UUID를 입력해 주세요.";
                case "지급사유" -> textIssue(field, text(cell), 300);
                case "지급구분" -> textIssue(field, text(cell), 100);
                case "비고" -> textIssue(field, text(cell), 2000);
                case "강의기간", "세무구분", "과세대상금액", "부가세", "원천징수액", "실지급액", "지급일"
                        -> "교육 일정 또는 지급 검토에서 관리하는 항목입니다. 이 열은 비워 주세요.";
                case "상태" -> Set.of("초안", "DRAFT").contains(text(cell))
                        ? null : "지급 초안만 등록할 수 있습니다. 상태는 초안으로 입력하거나 비워 주세요.";
                default -> null;
            };
            if (paymentIssue != null) return paymentIssue;
        }
        if (template == ImportTemplate.COURSES) {
            String courseIssue = courseIssue(field, cell);
            if (courseIssue != null) return courseIssue;
        }
        if (template == ImportTemplate.INSTRUCTORS) return instructorIssue(field, cell);
        if (template == ImportTemplate.EDUCATION) {
            String educationIssue = educationIssue(field, cell);
            if (educationIssue != null) return educationIssue;
        }
        if (template == ImportTemplate.BOOKS) {
            String bookIssue = bookIssue(field, cell);
            if (bookIssue != null) return bookIssue;
        }
        if (template == ImportTemplate.PLATFORM) {
            if ("서비스".equals(field)) return textIssue(field, text(cell), 200);
            if ("상태".equals(field) || "정산".equals(field)) return textIssue(field, text(cell), 100);
        }
        return switch (field) {
            case "연도" -> between(cell, 2000, 2200) ? null : "2000~2200 사이의 연도를 입력해 주세요.";
            case "교육분기" -> SEASON_LABELS.containsValue(season(cell))
                    ? null : "동계, 상반기, 하계, 하반기, 미분류 중 하나를 입력해 주세요.";
            case "교육시작일", "교육종료일", "주문일", "지급일" -> date(cell) != null
                    ? null : "유효한 날짜를 입력해 주세요. 예) 2027-01-31";
            case "계약기간", "강의기간" -> dateRange(cell) != null
                    ? null : "시작일과 종료일을 날짜순으로 입력해 주세요. 예) 2027-01-01 ~ 2027-01-31";
            case "부수" -> between(cell, 1, Integer.MAX_VALUE) ? null : "1~2,147,483,647 사이의 정수를 입력해 주세요.";
            case "인원" -> between(cell, 0, Integer.MAX_VALUE) ? null : "0~2,147,483,647 사이의 정수를 입력해 주세요.";
            case "강의시간", "기본 강의시간" -> decimalIssue(cell, 6, 2, "강의시간");
            case "원천징수액", "실지급액" -> decimalIssue(cell, 14, 4, "금액");
            case "매출액", "강사료", "교재비용", "단가", "기본금액", "교안제작비", "실비", "과세대상금액", "부가세"
                    -> decimalIssue(cell, 18, 0, "금액");
            case "기관", "과정코드" -> !text(cell).isEmpty() && text(cell).indexOf(0) < 0
                    ? null : field + " 값을 문자 또는 숫자로 입력해 주세요.";
            default -> null;
        };
    }

    private static String bookIssue(String field, Cell cell) {
        String value = text(cell);
        return switch (field) {
            case "과정명", "공급처" -> textIssue(field, value, 200);
            case "도서명" -> textIssue(field, value, 500);
            case "비고" -> textIssue(field, value, 2000);
            case "상태" -> Set.of("초안", "주문예정", "DRAFT").contains(value)
                    ? null : "신규 주문의 상태는 비워 두거나 초안으로 입력해 주세요.";
            case "출고" -> "출고는 주문을 확정한 후 출고 화면에서 등록해 주세요. 이 열은 비워 주세요.";
            default -> null;
        };
    }

    private static String educationIssue(String field, Cell cell) {
        String value = text(cell);
        return switch (field) {
            case "과정명" -> textIssue(field, value, 200);
            case "시간" -> value.codePoints().anyMatch(Character::isISOControl)
                    ? "시간에는 제어 문자를 입력할 수 없습니다." : textIssue(field, value, 100);
            case "방식" -> textIssue(field, value, 80);
            case "교재" -> textIssue(field, value, 1000);
            case "상태" -> Set.of("제안", "PROPOSED").contains(value)
                    ? null : "신규 교육의 상태는 비워 두거나 제안으로 입력해 주세요.";
            case "강사", "운영담당", "결과보고", "계산서", "정산", "강사료 지급", "계약서", "실적증명"
                    -> "교육 등록 후 해당 업무 화면에서 설정해 주세요. 이 열은 비워 주세요.";
            default -> null;
        };
    }

    private static String instructorIssue(String field, Cell cell) {
        String value = text(cell);
        return switch (field) {
            case "강사명", "주강의" -> textIssue(field, value, 200);
            case "지역", "학력" -> textIssue(field, value, 100);
            case "보조분야" -> {
                List<String> skills = instructorSkills(value);
                yield skills.isEmpty() || skills.size() > 30
                        || skills.stream().anyMatch(skill -> skill.length() > 200 || skill.indexOf(0) >= 0)
                        ? "보조분야는 쉼표 또는 줄바꿈으로 구분하고, 200자 이하로 최대 30개를 입력해 주세요." : null;
            }
            case "상태" -> Set.of("사용", "사용중", "ACTIVE").contains(value)
                    ? null : "신규 강사의 상태를 비워 두거나 사용중으로 입력해 주세요.";
            default -> null;
        };
    }

    private static String textIssue(String field, String value, int limit) {
        return value.isEmpty() || value.length() > limit || value.indexOf(0) >= 0
                ? field + " 값을 " + limit + "자 이하의 문자 또는 숫자로 입력해 주세요." : null;
    }

    static List<String> instructorSkills(String value) {
        if (value == null) return List.of();
        return Arrays.stream(value.split("[,\\r\\n]")).map(String::strip)
                .filter(skill -> !skill.isEmpty()).distinct().toList();
    }

    private static String courseIssue(String field, Cell cell) {
        String value = text(cell);
        int limit = switch (field) {
            case "과정명" -> 200;
            case "분류" -> 100;
            case "기본 방식" -> 80;
            case "기본 교재" -> 1000;
            case "교육목표" -> 4000;
            case "커리큘럼" -> 12000;
            default -> 0;
        };
        if (limit > 0 && (value.isEmpty() || value.length() > limit || value.indexOf(0) >= 0)) {
            return field + " 값을 " + limit + "자 이하의 문자 또는 숫자로 입력해 주세요.";
        }
        if ("상태".equals(field) && !Set.of("사용", "사용중", "ACTIVE").contains(value)) {
            return "신규 과정의 상태를 비워 두거나 사용중으로 입력해 주세요.";
        }
        if ("검토상태".equals(field) && !Set.of("검토대기", "검토필요", "PENDING").contains(value)) {
            return "신규 과정의 검토상태를 비워 두거나 검토대기로 입력해 주세요.";
        }
        return null;
    }

    static Object duplicateValue(String field, Cell cell) {
        return switch (field) {
            case "교육분기" -> season(cell);
            case "교육시작일", "교육종료일", "주문일", "지급일" -> date(cell);
            case "계약기간", "강의기간" -> dateRange(cell);
            case "연도", "부수", "인원", "강의시간", "기본 강의시간", "원천징수액", "실지급액",
                 "매출액", "강사료", "교재비용", "단가", "기본금액", "교안제작비", "실비", "과세대상금액", "부가세" -> number(cell);
            default -> cell.getCellType() == CellType.BOOLEAN ? cell.getBooleanCellValue() : text(cell);
        };
    }

    static String season(Cell cell) {
        String value = text(cell).toUpperCase(Locale.ROOT);
        return SEASON_LABELS.getOrDefault(value, value);
    }

    static LocalDate date(Cell cell) {
        if (cell == null) return null;
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            try {
                var value = cell.getLocalDateTimeCellValue();
                return value != null && value.getYear() <= 9999 ? value.toLocalDate() : null;
            } catch (DateTimeException | IllegalArgumentException ex) {
                return null;
            }
        }
        return parseDate(text(cell));
    }

    private static LocalDate parseDate(String source) {
        if (source.endsWith(".")) source = source.substring(0, source.length() - 1).stripTrailing();
        Matcher matcher = DATE.matcher(source);
        if (!matcher.matches()) return null;
        try {
            int year = Integer.parseInt(matcher.group(1));
            return year > 0 ? LocalDate.of(year, Integer.parseInt(matcher.group(3)), Integer.parseInt(matcher.group(4))) : null;
        } catch (DateTimeException ex) {
            return null;
        }
    }

    static DateRange dateRange(Cell cell) {
        String[] ends = RANGE_SEPARATOR.split(text(cell), -1);
        if (ends.length != 2) return null;
        LocalDate start = parseDate(ends[0]);
        LocalDate end = parseDate(ends[1]);
        return start != null && end != null && !end.isBefore(start) ? new DateRange(start, end) : null;
    }

    private static boolean between(Cell cell, int min, int max) {
        BigDecimal value = number(cell);
        return value != null && value.scale() <= 0 && value.compareTo(BigDecimal.valueOf(min)) >= 0
                && value.compareTo(BigDecimal.valueOf(max)) <= 0;
    }

    private static String decimalIssue(Cell cell, int integerDigits, int scale, String label) {
        BigDecimal value = number(cell);
        if (value != null && value.scale() <= scale && value.compareTo(BigDecimal.TEN.pow(integerDigits)) < 0) return null;
        String format = scale == 0 ? "정수" : "소수 " + scale + "자리 이하";
        return label + "은 0 이상, 정수부 " + integerDigits + "자리 이하(" + format + ")로 입력해 주세요.";
    }

    static BigDecimal number(Cell cell) {
        if (cell.getCellType() == CellType.NUMERIC) {
            if (DateUtil.isCellDateFormatted(cell)) return null;
            BigDecimal value = new BigDecimal(NumberToTextConverter.toText(cell.getNumericCellValue()));
            return value.signum() < 0 ? null : value.stripTrailingZeros();
        }
        String source = text(cell);
        return NUMBER.matcher(source).matches() ? new BigDecimal(source.replace(",", "")).stripTrailingZeros() : null;
    }

    static String text(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue().strip();
            case NUMERIC -> NumberToTextConverter.toText(cell.getNumericCellValue());
            default -> "";
        };
    }

    record DateRange(LocalDate start, LocalDate end) {}
}
