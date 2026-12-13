package kr.co.eduinsoft.eduops.payee;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRecord;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureReveal;
import kr.co.eduinsoft.eduops.payee.mapper.PayeeSecureMapper;
import kr.co.eduinsoft.eduops.payee.service.PayeeSecureService;
import kr.co.eduinsoft.eduops.payee.web.PayeeSecureController;
import kr.co.eduinsoft.eduops.payee.web.PayeeSecureController.RevealRequest;
import kr.co.eduinsoft.eduops.payee.web.PayeeSecureController.SaveAccountRequest;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;
import java.util.UUID;

import static kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.SensitiveField.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PayeeSecureServiceTest {
    private static final String PURPOSE = "PAYMENT_PREPARATION";
    private final UUID payee = UUID.randomUUID(), revision = UUID.randomUUID(), user = UUID.randomUUID();
    private final PayeeSecureMapper mapper = mock(PayeeSecureMapper.class);
    private final OpenBaoTransitClient transit = mock(OpenBaoTransitClient.class);
    private final SecurityUserMapper users = mock(SecurityUserMapper.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final AuditService audit = mock(AuditService.class);
    private final EduUserPrincipal actor = mock(EduUserPrincipal.class);
    private final PayeeSecureService service = new PayeeSecureService(mapper, transit, users, passwords, audit);
    private final PayeeSecureController controller = new PayeeSecureController(service, audit);
    private final SaveAccountRequest request = new SaveAccountRequest("0000-0000", "synthetic", "demo", PURPOSE);
    private final PayeeSecureRecord record = new PayeeSecureRecord(revision, payee, 1, "cipher-a", "cipher-b", "demo");

    PayeeSecureServiceTest() {
        when(actor.getId()).thenReturn(user);
        when(actor.getLoginId()).thenReturn("tester");
    }

    @Test
    void diagnosticStringsOmitSecrets() {
        assertThat(request.toString()).isEqualTo("SaveAccountRequest[REDACTED]");
        assertThat(new RevealRequest("test-only", PURPOSE).toString()).isEqualTo("RevealRequest[REDACTED]");
        assertThat(record.toString()).isEqualTo("PayeeSecureRecord[REDACTED]");
        assertThat(new PayeeSecureReveal("demo", "00000000", "synthetic").toString())
                .isEqualTo("PayeeSecureReveal[REDACTED]");
    }

    @Test
    void scopeAndPurposeAreRequiredBeforeReauthentication() {
        assertThatThrownBy(() -> service.revealAccount(actor, payee, revision, "test-only", null))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("INVALID_REASON_CODE"));
        assertThatThrownBy(() -> service.revealAccount(actor, payee, revision, "test-only", PURPOSE))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("PAYEE_SECURE_SCOPE_REQUIRED"));
        verifyNoInteractions(users, passwords, transit);
        verify(mapper, never()).findRevision(any(), any());
    }

    private void allowReveal(boolean authenticated) {
        when(mapper.lockPayeeSecureAccess(payee, user, "REVEAL")).thenReturn(1);
        when(users.findById(user)).thenReturn(new EmployeeUser(user, "tester", "test", "hash", true,
                false, 1, 0, null, null, null, null));
        when(passwords.matches("test-only", "hash")).thenReturn(authenticated);
    }

    @Test
    void incorrectPasswordPreventsReadingCiphertext() {
        allowReveal(false);
        assertThatThrownBy(() -> service.revealAccount(actor, payee, revision, "test-only", PURPOSE))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("REAUTHENTICATION_FAILED"));
        verify(mapper, never()).findRevision(any(), any());
        verifyNoInteractions(transit);
    }

    @Test
    void secondDecryptionFailureDoesNotReturnPartialData() {
        allowReveal(true);
        when(mapper.findRevision(payee, revision)).thenReturn(record);
        when(transit.decrypt(payee, revision, BANK_ACCOUNT, "cipher-a")).thenReturn("00000000");
        when(transit.decrypt(payee, revision, ACCOUNT_HOLDER, "cipher-b"))
                .thenThrow(new OpenBaoTransitClient.OpenBaoUnavailableException());
        assertThatThrownBy(() -> service.revealAccount(actor, payee, revision, "test-only", PURPOSE))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("CRYPTO_UNAVAILABLE"));
        verify(audit).recordIndependent(user, "tester", "PAYEE_SECURE_REVEAL", "PAYEE_SECURE", revision.toString(),
                "FAILURE", Map.of("payeeId", payee.toString(), "reasonCode", PURPOSE, "reason", "CRYPTO_UNAVAILABLE"));
        verifyNoMoreInteractions(audit);
    }

    private void allowWrite() {
        when(mapper.lockPayeeSecureAccess(payee, user, "WRITE")).thenReturn(1);
        when(mapper.findActivePayee(payee)).thenReturn(payee);
        when(mapper.nextRevisionNo(payee)).thenReturn(1);
        when(transit.encrypt(payee, revision, BANK_ACCOUNT, "00000000")).thenReturn("cipher-a");
    }

    @Test
    void persistsOnlyEncryptedFields() {
        allowWrite();
        when(transit.encrypt(payee, revision, ACCOUNT_HOLDER, "synthetic")).thenReturn("cipher-b");
        controller.saveAccount(actor, payee, revision, request);
        verify(mapper).insertRevision(revision, payee, 1, "cipher-a", "cipher-b", "demo", user);
    }

    @Test
    void failedEncryptionLeavesNoRevisionAndAuditsOnlyMetadata() {
        allowWrite();
        when(transit.encrypt(payee, revision, ACCOUNT_HOLDER, "synthetic"))
                .thenThrow(new OpenBaoTransitClient.OpenBaoUnavailableException());
        assertThatThrownBy(() -> controller.saveAccount(actor, payee, revision, request))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo("CRYPTO_UNAVAILABLE"));
        verify(mapper, never()).insertRevision(any(), any(), anyInt(), any(), any(), any(), any());
        verify(audit).record(user, "tester", "PAYEE_SECURE_WRITE", "PAYEE_SECURE", revision.toString(),
                "FAILURE", Map.of("payeeId", payee.toString(), "reasonCode", PURPOSE, "reason", "CRYPTO_UNAVAILABLE"));
        verifyNoMoreInteractions(audit);
    }
}
