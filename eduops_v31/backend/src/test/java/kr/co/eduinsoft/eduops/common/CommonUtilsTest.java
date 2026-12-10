package kr.co.eduinsoft.eduops.common;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.util.CsvSafeUtil;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.common.util.SortAllowlist;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonUtilsTest {

    @Test
    void mapsMonthsToKoreanEducationSeasons() {
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 1, 1))).isEqualTo("WINTER");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 2, 28))).isEqualTo("WINTER");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 3, 1))).isEqualTo("FIRST_HALF");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 5, 31))).isEqualTo("FIRST_HALF");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 6, 1))).isEqualTo("SUMMER");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 8, 31))).isEqualTo("SUMMER");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 9, 1))).isEqualTo("SECOND_HALF");
        assertThat(KoreanBusinessDate.defaultSeasonCode(LocalDate.of(2026, 12, 31))).isEqualTo("SECOND_HALF");
    }

    @Test
    void neutralizesCsvFormulaInjection() {
        assertThat(CsvSafeUtil.escapeCsvCell("=CMD|'/C calc'!A0")).isEqualTo("\"'=CMD|'/C calc'!A0\"");
        assertThat(CsvSafeUtil.escapeCsvCell("+SUM(A1:A2)")).isEqualTo("\"'+SUM(A1:A2)\"");
        assertThat(CsvSafeUtil.escapeCsvCell("-1+1")).isEqualTo("\"'-1+1\"");
        assertThat(CsvSafeUtil.escapeCsvCell("@HYPERLINK")).isEqualTo("\"'@HYPERLINK\"");
        assertThat(CsvSafeUtil.escapeCsvCell("normal \"text\"")).isEqualTo("\"normal \"\"text\"\"\"");
    }

    @Test
    void rejectsSortKeysOutsideAllowlist() {
        Map<String, String> allowlist = Map.of("name,asc", "name ASC");
        assertThat(SortAllowlist.resolve("name,asc", allowlist, "id DESC")).isEqualTo("name ASC");
        assertThat(SortAllowlist.resolve("", allowlist, "id DESC")).isEqualTo("id DESC");
        assertThatThrownBy(() -> SortAllowlist.resolve("name; DROP TABLE", allowlist, "id DESC"))
                .isInstanceOf(BusinessException.class);
    }
}
