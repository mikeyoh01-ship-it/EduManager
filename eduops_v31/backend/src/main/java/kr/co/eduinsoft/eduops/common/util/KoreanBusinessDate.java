package kr.co.eduinsoft.eduops.common.util;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

public final class KoreanBusinessDate {

    public static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

    private KoreanBusinessDate() {
    }

    public static LocalDate today() {
        return LocalDate.now(SEOUL_ZONE);
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(SEOUL_ZONE));
    }

    public static short currentYear() {
        return (short) today().getYear();
    }

    public static String defaultSeasonCode(LocalDate date) {
        int month = date.getMonthValue();
        if (month <= 2) {
            return "WINTER";
        }
        if (month <= 5) {
            return "FIRST_HALF";
        }
        if (month <= 8) {
            return "SUMMER";
        }
        return "SECOND_HALF";
    }

    public static String currentSeasonCode() {
        return defaultSeasonCode(today());
    }
}
