package kr.co.eduinsoft.eduops.task;

import java.time.LocalDate;

public record ContractDeadline(Type type, LocalDate dueDate, String status, long version) {
    public enum Type {
        PAYMENT_RECEIPT, INSTRUCTOR_PAYMENT_DUE, PERFORMANCE_CERTIFICATE
    }
}
