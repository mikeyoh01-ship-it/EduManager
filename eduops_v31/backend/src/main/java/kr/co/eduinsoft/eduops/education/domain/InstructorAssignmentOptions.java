package kr.co.eduinsoft.eduops.education.domain;

import java.util.List;
import java.util.UUID;

public record InstructorAssignmentOptions(List<InstructorOption> instructors, List<SessionOption> sessions) {
    public record InstructorOption(UUID id, String name, String primarySkill) { }
    public record SessionOption(UUID id, java.time.OffsetDateTime startAt, java.time.OffsetDateTime endAt, String title) { }
}
