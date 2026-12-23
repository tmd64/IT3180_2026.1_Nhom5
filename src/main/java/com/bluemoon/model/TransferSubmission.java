package com.bluemoon.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record TransferSubmission(long id, String apartmentCode, String feeName, String period,
                                 String payerName, LocalDate transferredOn, BigDecimal amount, String reference,
                                 Status status, String reviewNote, Long paymentId, BankTransaction.TransferMatch statement, BigDecimal balance) {
    public static String allocation(BigDecimal amount, BigDecimal balance) {
        var format = java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("vi-VN"));
        var applied = amount.min(balance);
        return "Còn nợ " + format.format(balance) + " đ · Cấn trừ " + format.format(applied)
                + " đ · Nộp dư " + format.format(amount.subtract(applied)) + " đ";
    }

    public enum Status { PENDING, CONFIRMED, REJECTED }
}
