package com.bluemoon.service;

import static com.bluemoon.model.Domain.VIETNAM;
import com.bluemoon.dao.TransferRepository;
import com.bluemoon.model.Domain.AppUser;
import com.bluemoon.model.Domain.Role;
import com.bluemoon.model.TransferSubmission;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

public final class TransferService {
    private final TransferRepository repository;

    public TransferService(TransferRepository repository) {
        this.repository = repository;
    }

    public static final String QR_MESSAGE = "Hệ thống sẽ tự cập nhật khi thanh toán thành công.";

    public boolean automaticQr() {
        return repository.automaticQr();
    }

    public long awaitQr(AppUser user, long chargeId, BigDecimal balance) throws SQLException, InterruptedException {
        if (!automaticQr()) throw new SecurityException("Giao dịch cần được đối soát.");
        AccessRules.requireRole(user, Role.RESIDENT);
        BillingRules.validatePaymentAmount(balance);
        // Both interfaces wait on a virtual thread, without holding a database connection.
        Thread.sleep(java.time.Duration.ofSeconds(10));
        AccessRules.requireRole(user, Role.RESIDENT);
        return repository.settleQr(user.id(), chargeId, balance, LocalDate.now(VIETNAM));
    }

    public void reportQr(AppUser user, long chargeId, BigDecimal balance) throws SQLException {
        submit(user, chargeId, balance, user.displayName(), LocalDate.now(VIETNAM), "QR-" + java.util.UUID.randomUUID());
    }

    public List<TransferSubmission> list(AppUser user) throws SQLException {
        AccessRules.requireAnyRole(user, Role.RESIDENT, Role.ACCOUNTANT);
        return repository.list(user);
    }

    public void submit(AppUser user, long chargeId, BigDecimal amount, String payerName, LocalDate transferredOn,
                       String reference) throws SQLException {
        AccessRules.requireRole(user, Role.RESIDENT);
        BillingRules.validatePaymentAmount(amount);
        String payer = payerName == null ? "" : payerName.strip().replaceAll("\\s+", " ");
        if (payer.isEmpty() || payer.length() > 50) {
            throw new IllegalArgumentException("Tên người chuyển khoản phải có từ 1 đến 50 ký tự.");
        }
        String bankReference = reference == null ? "" : reference.strip();
        if (bankReference.isEmpty() || bankReference.length() > 120) {
            throw new IllegalArgumentException("Mã giao dịch ngân hàng phải có từ 1 đến 120 ký tự.");
        }
        if (transferredOn == null || transferredOn.isBefore(LocalDate.of(1970, 1, 2))
                || transferredOn.isAfter(LocalDate.now(VIETNAM))) {
            throw new IllegalArgumentException("Ngày chuyển khoản chưa hợp lệ.");
        }
        repository.submit(user.id(), chargeId, amount, payer, transferredOn, bankReference);
    }

    public long confirm(AppUser user, long submissionId) throws SQLException {
        return confirm(user, submissionId, null);
    }

    public long confirm(AppUser user, long submissionId, Long transactionId) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        var report = list(user).stream().filter(row -> row.id() == submissionId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy báo chuyển khoản."));
        return confirm(user, submissionId, transactionId, report.balance());
    }

    public long confirm(AppUser user, long submissionId, Long transactionId, BigDecimal expectedBalance) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (transactionId != null && transactionId <= 0) throw new IllegalArgumentException("Giao dịch sao kê không hợp lệ.");
        return repository.confirm(user.id(), submissionId, transactionId, expectedBalance);
    }

    public void reject(AppUser user, long submissionId, String reason) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        String normalized = reason == null ? "" : reason.strip();
        if (normalized.isEmpty() || normalized.length() > 500) {
            throw new IllegalArgumentException("Lý do từ chối phải có từ 1 đến 500 ký tự.");
        }
        repository.reject(user.id(), submissionId, normalized);
    }
}
