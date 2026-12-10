package kr.co.eduinsoft.eduops.instructor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record Instructor(UUID id, String name, String primarySkill, String region, String education,
                         String school, String note, String[] skills, boolean active, long version) {

    public record Contact(String phone, String email, long version) {}

    public record Payee(UUID id, String name, String type, boolean active) {}

    public record PayeeLinks(long version, List<Payee> linked, List<Payee> candidates) {}

    public record ScheduleRow(UUID assignmentId, UUID sessionId, String organizationName, String courseName,
                              String courseStatus, LocalDate runStart, LocalDate runEnd, String sessionTitle,
                              OffsetDateTime startAt, OffsetDateTime endAt) {}

    public record Profile(@NotBlank @Size(max = 200) String name,
                          @Size(max = 200) String primarySkill,
                          @Size(max = 100) String region,
                          @Size(max = 100) String education,
                          @Size(max = 200) String school,
                          @Size(max = 2000) String note,
                          @NotNull @Size(max = 30) List<@NotBlank @Size(max = 200) String> skills) {
        public Profile normalized() {
            return new Profile(name.strip(), clean(primarySkill), clean(region), clean(education), clean(school),
                    clean(note), skills.stream().map(String::strip).distinct().sorted().toList());
        }

        private static String clean(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }
    }
}
