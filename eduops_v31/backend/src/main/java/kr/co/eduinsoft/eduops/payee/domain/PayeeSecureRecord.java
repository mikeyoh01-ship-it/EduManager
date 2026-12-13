package kr.co.eduinsoft.eduops.payee.domain;

import java.util.UUID;

public record PayeeSecureRecord(
        UUID id,
        UUID payeeId,
        int revisionNo,
        String accountCipher,
        String holderCipher,
        String bankName
) {
    @Override public String toString() { return "PayeeSecureRecord[REDACTED]"; }
}
