package kr.co.eduinsoft.eduops.payee.mapper;

import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRecord;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureRevision;
import kr.co.eduinsoft.eduops.payee.domain.PayeeSecureAccess;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;
import java.util.List;

@Mapper
public interface PayeeSecureMapper {

    int lockPayeeWrites(@Param("payeeId") UUID payeeId);

    UUID findPayee(@Param("payeeId") UUID payeeId);

    Integer lockPayeeSecureAccess(@Param("payeeId") UUID payeeId, @Param("userId") UUID userId, @Param("action") String action);

    List<PayeeSecureAccess> findPayeeSecureAccess(@Param("payeeId") UUID payeeId);

    void deletePayeeSecureAccess(@Param("payeeId") UUID payeeId, @Param("userId") UUID userId);

    void insertPayeeSecureAccess(@Param("payeeId") UUID payeeId, @Param("userId") UUID userId,
                                 @Param("action") String action, @Param("grantedBy") UUID grantedBy);

    UUID findActivePayee(@Param("payeeId") UUID payeeId);

    int nextRevisionNo(@Param("payeeId") UUID payeeId);

    int insertRevision(
            @Param("id") UUID id,
            @Param("payeeId") UUID payeeId,
            @Param("revisionNo") int revisionNo,
            @Param("accountCipher") String accountCipher,
            @Param("holderCipher") String holderCipher,
            @Param("bankName") String bankName,
            @Param("actorId") UUID actorId
    );

    List<PayeeSecureRevision> listAccountRevisions(@Param("payeeId") UUID payeeId);

    PayeeSecureRevision findRevisionSummary(@Param("payeeId") UUID payeeId, @Param("secureRecordId") UUID secureRecordId);

    PayeeSecureRecord findRevision(@Param("payeeId") UUID payeeId, @Param("secureRecordId") UUID secureRecordId);
}
