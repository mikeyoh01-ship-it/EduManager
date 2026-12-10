package kr.co.eduinsoft.eduops.education.domain;

import java.util.List;
import java.util.UUID;

public record InstructorAssignment(UUID id, UUID runId, UUID instructorId, String instructorName,
        String primarySkill, String feeUnit, String status, long version, List<UUID> sessionIds) { }
