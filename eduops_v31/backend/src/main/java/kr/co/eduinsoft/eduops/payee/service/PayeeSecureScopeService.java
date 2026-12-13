package kr.co.eduinsoft.eduops.payee.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureAccess;
import kr.co.eduinsoft.eduops.payee.mapper.PayeeSecureMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "eduops.payee.secure", name = "enabled", havingValue = "true")
public class PayeeSecureScopeService {
    private static final Set<String> ACTIONS = Set.of("WRITE", "REVEAL", "LINK");
    private final PayeeSecureMapper mapper;
    private final SecurityUserMapper users;
    private final AuditService audit;

    public PayeeSecureScopeService(PayeeSecureMapper mapper, SecurityUserMapper users, AuditService audit) {
        this.mapper = mapper;
        this.users = users;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PayeeSecureAccess> list(UUID payeeId) {
        requirePayee(payeeId);
        return mapper.findPayeeSecureAccess(payeeId);
    }

    @Transactional
    public List<PayeeSecureAccess> replace(EduUserPrincipal actor, UUID payeeId, UUID userId, List<String> actions) {
        requirePayee(payeeId);
        if (actor.getId().equals(userId)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SELF_SCOPE_GRANT_FORBIDDEN", "본인에게 직접 민감정보 범위를 부여할 수 없습니다.");
        }
        var targetUser = users.findById(userId);
        if (targetUser == null || !targetUser.active()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "ACTIVE_USER_NOT_FOUND", "활성 사용자를 찾을 수 없습니다.");
        }
        List<String> normalized = actions == null ? List.of() : actions.stream().distinct().sorted().toList();
        if (!ACTIONS.containsAll(normalized)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_SECURE_SCOPE", "허용되지 않은 민감정보 범위입니다.");
        }
        mapper.lockPayeeWrites(payeeId);
        List<String> previous = mapper.findPayeeSecureAccess(payeeId).stream()
                .filter(row -> row.userId().equals(userId)).map(PayeeSecureAccess::action).sorted().toList();
        mapper.deletePayeeSecureAccess(payeeId, userId);
        normalized.forEach(action -> mapper.insertPayeeSecureAccess(payeeId, userId, action, actor.getId()));
        audit.record(actor.getId(), actor.getLoginId(), "PAYEE_SECURE_SCOPE_UPDATE", "PAYEE_SECURE",
                payeeId.toString(), "SUCCESS", Map.of("userId", userId.toString(), "previous", previous, "current", normalized));
        return normalized.stream().map(action -> new PayeeSecureAccess(userId, action)).toList();
    }

    private void requirePayee(UUID payeeId) {
        if (mapper.findPayee(payeeId) == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PAYEE_NOT_FOUND", "지급대상을 찾을 수 없습니다.");
        }
    }
}
