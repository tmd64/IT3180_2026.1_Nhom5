package com.bluemoon.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record BankTransaction(long id, Input input, Long paymentId, Long chargeId, Long contributionId,
                              TransferMatch transfer, List<Receipt> receipts) {
    public record Receipt(long id, String reference, String payer) {
        @Override public String toString() {
            return "PT-" + id + " · " + payer + " · " + reference;
        }
    }

    public record TransferMatch(long transactionId, String bankReference, long submissionId, String reportedReference,
                                long chargeId, Long paymentId, BigDecimal balance) {
        public String action() {
            return paymentId == null ? "Xác nhận đã nhận tiền" : "Ghép với phiếu đã thu";
        }

        public String label() {
            return (paymentId == null ? "Sao kê xác nhận báo chuyển khoản này" : "Đã thu theo phiếu #" + paymentId)
                    + " · BM" + chargeId + " · " + bankReference
                    + (bankReference.equalsIgnoreCase(reportedReference) ? "" : " · Cư dân báo " + reportedReference);
        }
    }

    public boolean pending() {
        return paymentId == null && contributionId == null;
    }

    public String matchLabel() {
        if (!receipts.isEmpty()) return "Cần xác minh · Trùng khoản, ngày và số tiền với " + receipts;
        if (transfer != null) return transfer.label();
        if (contributionId != null) return "Đóng góp #" + contributionId;
        return pending() ? "Chờ xử lý" : "BM" + chargeId + " · Phiếu #" + paymentId;
    }

    public record Input(String reference, LocalDate date, BigDecimal amount, String payer, String description) {}
}
