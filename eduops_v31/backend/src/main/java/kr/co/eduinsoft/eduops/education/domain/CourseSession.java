package kr.co.eduinsoft.eduops.education.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CourseSession(UUID id, UUID runId, OffsetDateTime startAt, OffsetDateTime endAt,
                            String title, long version) { }
