package kr.co.eduinsoft.eduops.education.domain;

import java.util.UUID;

public record InstructorAssignmentRow(UUID id, UUID runId, UUID instructorId, String instructorName,
                                      String primarySkill, String feeUnit, String status, long version) { }
