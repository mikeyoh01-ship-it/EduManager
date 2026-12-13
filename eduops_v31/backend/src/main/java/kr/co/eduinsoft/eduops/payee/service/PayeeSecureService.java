package kr.co.eduinsoft.eduops.payee.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRecord;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRevision;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureReveal;
import kr.co.eduinsoft.eduops.payee.mapper.PayeeSecureMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "eduops.payee.secure", name = "enabled", havingValue = "true")
public class PayeeSecureService {

    private static final List<String> ALLOWED_REASONS = List.of(
            "PAYMENT_PREPARATION", "PAYMENT_CORRECTION", "SETTLEMENT_RECONCILIATION");

    private final PayeeSecureMapper mapper;
    private final OpenBaoTransitClient transitClient;
    private final SecurityUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public PayeeSecureService(
            PayeeSecureMapper mapper,
            OpenBaoTransitClient transitClient,
            SecurityUserMapper userMapper,
            PasswordEncoder passwordEncoder,
            AuditService auditService
    ) {
        this.mapper = mapper;
        this.transitClient = transitClient;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional
    public void checkRegistration(EduUserPrincipal actor, UUID payeeId) {
        requireScope(actor, payeeId, "WRITE", payeeId);
    }

    @Transactional
    public List<PayeeSecureRevision> revisions(EduUserPrincipal actor, UUID payeeId) {
        requireScope(actor, payeeId, "REVEAL", payeeId);
        return mapper.listAccountRevisions(payeeId);
    }

    @Transactional
    public PayeeSecureRevision saveAccount(
            EduUserPrincipal actor,
            UUID payeeId,
            UUID secureRecordId,
            String rawAccountNumber,
            String rawAccountHolder,
            String rawBankName,
            String reasonCode
    ) {
        requireScope(actor, payeeId, "WRITE", secureRecordId);
        String accountNumber = normalizeAccountNumber(rawAccountNumber);
        String accountHolder = normalizeText(rawAccountHolder, 100, "accountHolder");
        String bankName = normalizeText(rawBankName, 100, "bankName");
        requireReason(reasonCode);
        PayeeSecureRevision priorRevision = mapper.findRevisionSummary(payeeId, secureRecordId);
        if (priorRevision != null) {
            return priorRevision;
        }
        if (mapper.findActivePayee(payeeId) == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PAYEE_NOT_FOUND", "지급대상을 찾을 수 없습니다.");
        }

        int revisionNo = mapper.nextRevisionNo(payeeId);
        String accountCipher = transitClient.encrypt(payeeId, secureRecordId,
                OpenBaoTransitClient.SensitiveField.BANK_ACCOUNT, accountNumber);
        String holderCipher = transitClient.encrypt(payeeId, secureRecordId,
                OpenBaoTransitClient.SensitiveField.ACCOUNT_HOLDER, accountHolder);
        mapper.insertRevision(secureRecordId, payeeId, revisionNo, accountCipher, holderCipher,
                bankName, actor.getId());
        auditService.record(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_WRITE", "PAYEE_SECURE",
                secureRecordId.toString(), "SUCCESS",
                Map.of("payeeId", payeeId.toString(), "revision", revisionNo, "reasonCode", reasonCode,
                        "fields", List.of("account", "holder")));
        return new PayeeSecureRevision(secureRecordId, payeeId, revisionNo);
    }

    @Transactional
    public PayeeSecureReveal revealAccount(
            EduUserPrincipal actor,
            UUID payeeId,
            UUID secureRecordId,
            String currentPassword,
            String reasonCode
    ) {
        requireReason(reasonCode);
        requireScope(actor, payeeId, "REVEAL", secureRecordId);
        EmployeeUser currentUser = userMapper.findById(actor.getId());
        if (currentUser == null || !currentUser.active()
                || currentPassword == null
                || !passwordEncoder.matches(currentPassword, currentUser.passwordHash())) {
            auditService.recordIndependent(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_REVEAL", "PAYEE_SECURE",
                    secureRecordId.toString(), "DENIED",
                    Map.of("payeeId", payeeId.toString(), "reasonCode", reasonCode, "reason", "REAUTHENTICATION_FAILED"));
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "REAUTHENTICATION_FAILED", "비밀번호를 확인해 주세요.");
        }

        PayeeSecureRecord record = mapper.findRevision(payeeId, secureRecordId);
        if (record == null) {
            auditService.recordIndependent(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_REVEAL", "PAYEE_SECURE",
                    secureRecordId.toString(), "NOT_FOUND",
                    Map.of("payeeId", payeeId.toString(), "reasonCode", reasonCode));
            throw new BusinessException(HttpStatus.NOT_FOUND, "PAYEE_SECURE_NOT_FOUND", "지급대상 계좌 정보를 찾을 수 없습니다.");
        }

        try {
            String accountNumber = transitClient.decrypt(payeeId, secureRecordId,
                    OpenBaoTransitClient.SensitiveField.BANK_ACCOUNT, record.accountCipher());
            String accountHolder = transitClient.decrypt(payeeId, secureRecordId,
                    OpenBaoTransitClient.SensitiveField.ACCOUNT_HOLDER, record.holderCipher());
            auditService.record(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_REVEAL", "PAYEE_SECURE",
                    secureRecordId.toString(), "SUCCESS",
                    Map.of("payeeId", payeeId.toString(), "reasonCode", reasonCode,
                            "fields", List.of("account", "holder")));
            return new PayeeSecureReveal(record.bankName(), accountNumber, accountHolder);
        } catch (OpenBaoTransitClient.OpenBaoUnavailableException | IllegalArgumentException ex) {
            auditService.recordIndependent(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_REVEAL", "PAYEE_SECURE",
                    secureRecordId.toString(), "FAILURE",
                    Map.of("payeeId", payeeId.toString(), "reasonCode", reasonCode, "reason", "CRYPTO_UNAVAILABLE"));
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "CRYPTO_UNAVAILABLE",
                    "민감정보 복호화 서비스를 사용할 수 없습니다.");
        }
    }

    private void requireScope(EduUserPrincipal actor, UUID payeeId, String action, UUID targetId) {
        // Serialize with scope replacement before reading grants, without requiring UPDATE privileges.
        mapper.lockPayeeWrites(payeeId);
        if (Integer.valueOf(1).equals(mapper.lockPayeeSecureAccess(payeeId, actor.getId(), action))) return;
        auditService.recordIndependent(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_" + action,
                "PAYEE_SECURE", targetId.toString(), "DENIED",
                Map.of("payeeId", payeeId.toString(), "reason", "PAYEE_SCOPE_MISSING", "action", action));
        throw new BusinessException(HttpStatus.FORBIDDEN, "PAYEE_SECURE_SCOPE_REQUIRED",
                "해당 지급대상의 민감정보에 접근할 권한이 없습니다.");
    }

    private static String normalizeAccountNumber(String value) {
        if (value == null || !value.matches("[0-9 -]{4,64}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_NUMBER", "계좌번호 형식을 확인해 주세요.");
        }
        String normalized = value.replace(" ", "").replace("-", "");
        if (normalized.length() < 4 || normalized.length() > 34) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_NUMBER", "계좌번호 길이를 확인해 주세요.");
        }
        return normalized;
    }

    private static String normalizeText(String value, int maxLength, String field) {
        if (value == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_SECURE_INFO", "계좌 정보를 확인해 주세요.",
                    Map.of(field, "필수 항목입니다."));
        }
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_SECURE_INFO", "계좌 정보를 확인해 주세요.",
                    Map.of(field, "입력값을 확인해 주세요."));
        }
        return normalized;
    }

    private static void requireReason(String reasonCode) {
        if (reasonCode == null || !ALLOWED_REASONS.contains(reasonCode)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_REASON_CODE", "허용된 업무 목적 코드를 선택해 주세요.");
        }
    }
}
