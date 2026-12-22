package kr.co.eduinsoft.eduops.payment;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentWorkflow.*;
import kr.co.eduinsoft.eduops.payment.mapper.InstructorPaymentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaxVersionTest {
    private final InstructorPaymentMapper mapper = mock(InstructorPaymentMapper.class);
    private final AuditService audit = mock(AuditService.class);
    private final EduUserPrincipal actor = mock(EduUserPrincipal.class);
    private final UUID id = UUID.randomUUID();

    private State state(String status) {
        return new State(status, 3, UUID.randomUUID(), true, true, true,
                UUID.randomUUID(), UUID.randomUUID(), "EXEMPT", "synthetic-1",
                ONE, ZERO, ZERO, ONE, ONE, ZERO, ZERO, ZERO, null, null, null, ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ,  , ", "synthetic-2", "synthetic-10", "SYNTHETIC-1"})
    void missingOrWithdrawnVersionBlocksNewOperations(String versions) {
        when(actor.getId()).thenReturn(UUID.randomUUID());
        when(actor.hasPermission("INSTRUCTOR_PAYMENT", "READ_FINANCE")).thenReturn(true);
        when(actor.hasPermission("INSTRUCTOR_PAYMENT", "REVIEW")).thenReturn(true);
        var workflow = new InstructorPaymentWorkflowService(mapper, audit, versions);
        var review = new InstructorPaymentReviewService(mapper, workflow, audit);
        when(mapper.workflowState(any(), eq(id), anyBoolean())).thenReturn(state("REVIEWED"));
        var input = new InstructorPaymentReview.Request(3L, InstructorPaymentReview.TaxMode.EXEMPT,
                "synthetic-1", "test", ZERO, ZERO, ZERO, null, ZERO, ONE, ONE);
        assertEquals("INSTRUCTOR_PAYMENT_TAX_RULE_NOT_APPROVED",
                assertThrows(BusinessException.class, () -> review.save(actor, id, input)).getCode());
        assertEquals("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED", assertThrows(BusinessException.class,
                () -> workflow.advance(actor, id, UUID.randomUUID(), Step.APPROVE, new Advance(3L))).getCode());
        var transfer = new Transfer(3L, ONE, LocalDate.of(2026, 1, 1), "test", true, false);
        // A new idempotency key has no previous transfer row.
        when(mapper.matchingTransfer(any(), any(), eq(id), eq(transfer))).thenReturn(null);
        for (String status : List.of("APPROVED", "PARTIAL")) {
            when(mapper.workflowState(any(), eq(id), anyBoolean())).thenReturn(state(status));
            assertEquals("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED", assertThrows(BusinessException.class,
                    () -> workflow.confirmTransfer(actor, id, UUID.randomUUID(), transfer)).getCode());
        }
        verifyNoInteractions(audit);
    }

    @Test
    void trimsAndDeduplicatesConfiguredVersions() {
        var workflow = new InstructorPaymentWorkflowService(mapper, audit, " synthetic-2, ,synthetic-1,synthetic-2 ");
        assertEquals(List.of("synthetic-1", "synthetic-2"), workflow.approvedTaxVersions());
    }
}
