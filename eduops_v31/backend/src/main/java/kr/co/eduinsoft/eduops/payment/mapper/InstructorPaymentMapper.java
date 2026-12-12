package kr.co.eduinsoft.eduops.payment.mapper;

import kr.co.eduinsoft.eduops.payment.InstructorPayment.*;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentReview;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentWorkflow.*;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface InstructorPaymentMapper {
    boolean hasMatchingDraft(@Param("scope") Scope scope, @Param("draft") Draft draft);
    List<Row> findPage(@Param("filter") Filter filter, @Param("finance") boolean finance,
            @Param("sortField") String sortField, @Param("ascending") boolean ascending,
            @Param("limit") int limit, @Param("offset") long offset);
    long count(@Param("filter") Filter filter);
    List<AmountTotal> totals(@Param("filter") Filter filter);
    List<RunOption> runs(@Param("scope") Scope scope);
    List<PayeeOption> payees(@Param("scope") Scope scope, @Param("runId") UUID runId);
    Creation findCreation(@Param("scope") Scope scope, @Param("key") UUID key);
    int insert(@Param("scope") Scope scope, @Param("id") UUID id, @Param("key") UUID key,
            @Param("fingerprint") String fingerprint, @Param("draft") Draft draft);

    State workflowState(@Param("scope") Scope scope, @Param("id") UUID id, @Param("lock") boolean lock);
    int editDraft(@Param("scope") Scope scope, @Param("id") UUID id, @Param("edit") Edit edit,
            @Param("monetaryChanged") boolean monetaryChanged);
    int lockTransitionKey(@Param("key") String key);
    SavedTransition findTransition(@Param("actor") UUID actor, @Param("key") UUID key);
    int advance(@Param("scope") Scope scope, @Param("id") UUID id, @Param("version") long version,
            @Param("step") Step step);
    void recordTransition(@Param("id") UUID id, @Param("actor") UUID actor, @Param("key") UUID key,
            @Param("step") Step step, @Param("version") long version);

    InstructorPaymentReview.Saved latestTaxReview(@Param("id") UUID id);
    int updateTaxReview(@Param("scope") Scope scope, @Param("id") UUID id, @Param("version") long version,
            @Param("fields") InstructorPaymentReview.Saved fields);
    void insertTaxReview(@Param("id") UUID id, @Param("version") long version, @Param("actor") UUID actor,
            @Param("fields") InstructorPaymentReview.Saved fields);
    boolean hasAccountLinkScope(@Param("payee") UUID payee, @Param("actor") UUID actor);
    List<InstructorPaymentReview.AccountOption> accountOptions(@Param("payee") UUID payee, @Param("actor") UUID actor);
    int linkAccount(@Param("scope") Scope scope, @Param("id") UUID id, @Param("version") long version,
            @Param("account") UUID account);

    record Scope(UUID userId, boolean globalAccess) { }
    record Filter(Scope scope, Integer year, String season, String keyword, UUID organizationId, String status,
                  String taxMode, boolean mismatchOnly, String missingAmount) { }
}
