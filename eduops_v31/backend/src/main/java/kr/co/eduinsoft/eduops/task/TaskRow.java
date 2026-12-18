package kr.co.eduinsoft.eduops.task;

import java.time.LocalDate;
import java.util.UUID;

public record TaskRow(UUID id, String source, String organization, String subject, String taskType,
                      LocalDate dueDate, String owner, String status, boolean overdue, long version,
                      Integer renewalLeadDays, Boolean settlementDelayed) {
}
