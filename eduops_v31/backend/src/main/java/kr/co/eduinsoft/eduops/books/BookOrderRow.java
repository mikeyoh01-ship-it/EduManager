package kr.co.eduinsoft.eduops.books;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record BookOrderRow(
        UUID id, UUID orderId, int businessYear, String seasonCode, String organizationName,
        String courseName, String bookTitle, Integer quantity, BigDecimal unitPrice, BigDecimal amount,
        LocalDate orderDate, String supplierName, LocalDate shippedDate, String status, String note, long version
) { }
