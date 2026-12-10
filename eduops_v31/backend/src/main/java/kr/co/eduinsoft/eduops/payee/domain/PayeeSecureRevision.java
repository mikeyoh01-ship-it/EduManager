package kr.co.eduinsoft.eduops.payee.domain;

import java.util.UUID;

public record PayeeSecureRevision(
        UUID id,
        UUID payeeId,
        int revisionNo
) { }
