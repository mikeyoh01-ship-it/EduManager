package kr.co.eduinsoft.eduops.books.mapper;

import kr.co.eduinsoft.eduops.books.BookPaymentService.Candidate;
import kr.co.eduinsoft.eduops.books.BookPaymentService.Entry;
import kr.co.eduinsoft.eduops.books.BookPaymentService.Order;
import kr.co.eduinsoft.eduops.books.BookPaymentService.Payment;
import kr.co.eduinsoft.eduops.books.BookPaymentService.SavedRequest;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface BookPaymentMapper {
    int lock(@Param("key") String key);
    Order findOrder(@Param("id") UUID id, @Param("actor") UUID actor, @Param("global") boolean global,
            @Param("forUpdate") boolean forUpdate);
    SavedRequest findRequest(@Param("actor") UUID actor, @Param("key") UUID key);
    Payment findPayment(@Param("id") UUID id, @Param("actor") UUID actor, @Param("global") boolean global);
    List<UUID> allocatedOrders(@Param("payment") UUID payment);
    void insertReversalPayment(@Param("id") UUID id, @Param("original") UUID original, @Param("amount") BigDecimal amount);
    void insertReversal(@Param("original") UUID original, @Param("reversal") UUID reversal,
            @Param("replacement") UUID replacement, @Param("reason") String reason, @Param("actor") UUID actor);
    BigDecimal usedPayment(@Param("payment") UUID payment);
    BigDecimal payableAmount(@Param("order") UUID order);
    BigDecimal usedOrder(@Param("order") UUID order);
    void insertPayment(@Param("id") UUID id, @Param("amount") BigDecimal amount, @Param("paidAt") OffsetDateTime paidAt);
    void insertBookPayment(@Param("id") UUID id, @Param("organization") UUID organization);
    void insertRequest(@Param("actor") UUID actor, @Param("key") UUID key, @Param("payment") UUID payment,
            @Param("fingerprint") String fingerprint);
    void ensurePayable(@Param("order") UUID order, @Param("amount") BigDecimal amount);
    int insertAllocation(@Param("payment") UUID payment, @Param("order") UUID order, @Param("amount") BigDecimal amount);
    List<Candidate> candidates(@Param("organization") UUID organization);
    List<Entry> history(@Param("order") UUID order);
}
