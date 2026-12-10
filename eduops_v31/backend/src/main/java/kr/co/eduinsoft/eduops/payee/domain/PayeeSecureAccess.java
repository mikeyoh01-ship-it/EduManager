package kr.co.eduinsoft.eduops.payee.domain;

import java.util.UUID;

public record PayeeSecureAccess(UUID userId, String action) { }
