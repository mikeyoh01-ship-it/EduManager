package kr.co.eduinsoft.eduops.course.domain;

import java.math.BigDecimal;
import java.util.UUID;

public record CourseSummary(UUID id, String code, UUID revisionId, boolean active, String reviewStatus, long version,
                            int revisionNo, String name, String category, BigDecimal defaultHours,
                            String deliveryMode, String textbookNote, String objective, String curriculum) { }
