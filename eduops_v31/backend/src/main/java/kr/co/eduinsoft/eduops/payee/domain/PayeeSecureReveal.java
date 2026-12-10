package kr.co.eduinsoft.eduops.payee.domain;

public record PayeeSecureReveal(
        String bankName,
        String accountNumber,
        String accountHolder
) { }
