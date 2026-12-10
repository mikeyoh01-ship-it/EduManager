package kr.co.eduinsoft.eduops.platform.mapper;

import kr.co.eduinsoft.eduops.platform.PlatformBilling.Creation;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.Invoice;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.InvoiceRequest;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.Receipt;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.ReceiptRequest;
import kr.co.eduinsoft.eduops.platform.PlatformBilling.ReceiptState;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface PlatformBillingMapper {
    List<Invoice> invoices(@Param("contract") UUID contract);
    List<Receipt> receipts(@Param("contract") UUID contract);
    Invoice findInvoice(@Param("contract") UUID contract, @Param("invoice") UUID invoice);
    int lockInvoice(@Param("invoice") UUID invoice);
    Creation findInvoiceCreation(@Param("contract") UUID contract, @Param("actor") UUID actor, @Param("key") UUID key);
    Creation findReceiptCreation(@Param("invoice") UUID invoice, @Param("actor") UUID actor, @Param("key") UUID key);
    int insertInvoice(@Param("contract") UUID contract, @Param("id") UUID id, @Param("actor") UUID actor,
            @Param("key") UUID key, @Param("fingerprint") String fingerprint, @Param("fields") InvoiceRequest fields);
    int insertReceipt(@Param("id") UUID id, @Param("actor") UUID actor, @Param("key") UUID key,
            @Param("fingerprint") String fingerprint, @Param("fields") ReceiptRequest fields);
    int lockAdjustment(@Param("lockKey") String lockKey);
    ReceiptState findContractReceipt(@Param("contract") UUID contract, @Param("receipt") UUID receipt);
    List<UUID> receiptInvoices(@Param("receipt") UUID receipt);
    Creation findBatchReceiptCreation(@Param("contract") UUID contract, @Param("actor") UUID actor, @Param("key") UUID key);
    Creation findInvoiceAdjustment(@Param("actor") UUID actor, @Param("key") UUID key);
    Creation findReceiptAdjustment(@Param("actor") UUID actor, @Param("key") UUID key);
    int cancelInvoice(@Param("id") UUID id);
    void reverseReceipt(@Param("id") UUID id, @Param("original") UUID original, @Param("amount") BigDecimal amount);
    void insertInvoiceAdjustment(@Param("original") UUID original, @Param("replacement") UUID replacement,
            @Param("reason") String reason, @Param("actor") UUID actor, @Param("key") UUID key, @Param("fingerprint") String fingerprint);
    void insertReceiptAdjustment(@Param("original") UUID original, @Param("reversal") UUID reversal, @Param("replacement") UUID replacement,
            @Param("reason") String reason, @Param("actor") UUID actor, @Param("key") UUID key, @Param("fingerprint") String fingerprint);
    void insertAllocation(@Param("receipt") UUID receipt, @Param("invoice") UUID invoice, @Param("amount") BigDecimal amount);
}
