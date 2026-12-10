package kr.co.eduinsoft.eduops.education.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CourseRunOptions(List<OrganizationOption> organizations, List<CourseOption> courses,
                               List<SeasonOption> seasons) {
    public record OrganizationOption(UUID id, String name) { }
    public record CourseOption(UUID id, UUID revisionId, String code, String name, BigDecimal defaultHours,
                               String deliveryMode, String textbookNote) { }
    public record SeasonOption(int businessYear, String seasonCode, String name, int sortOrder) { }
}
