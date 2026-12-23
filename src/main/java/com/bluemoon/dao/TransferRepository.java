package com.bluemoon.dao;

import com.bluemoon.config.Database;
import com.bluemoon.model.Domain.AppUser;
import com.bluemoon.model.Domain.PaymentMethod;
import com.bluemoon.model.Domain.Role;
import com.bluemoon.model.TransferSubmission;
import com.bluemoon.model.TransferSubmission.Status;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class TransferRepository {
    private static final String VIEW = """
            SELECT s.id, COALESCE(c.apartment_code_snapshot, a.code) AS code, f.name,
                   CONCAT(LPAD(p.period_month, 2, '0'), '/', p.period_year) AS period,
                   s.payer_name, s.transferred_on, s.amount, s.reference, s.status, s.review_note, s.payment_id,
                   c.amount - %s AS balance
            FROM transfer_submissions s
            JOIN charges c ON c.id = s.charge_id
            JOIN apartments a ON a.id = c.apartment_id
            JOIN fee_types f ON f.id = c.fee_type_id
            JOIN billing_periods p ON p.id = c.billing_period_id
            JOIN app_users viewer ON viewer.id = ? AND viewer.active = TRUE
            WHERE viewer.role = 'ACCOUNTANT' OR (viewer.role = 'RESIDENT' AND viewer.apartment_id = c.apartment_id
                AND s.submitted_by = viewer.id)
            ORDER BY s.status = 'PENDING' DESC, s.id DESC
            """.formatted(AppRepository.chargePaidSql("c.id"));
    private final Database database;

    public TransferRepository(Database database) {
        this.database = database;
    }

    public boolean automaticQr() {
        return database.demoTransfers();
    }

    public long settleQr(long residentId, long chargeId, BigDecimal expectedBalance, LocalDate today) throws SQLException {
        if (!automaticQr()) throw new SecurityException("Giao dịch cần được đối soát.");
        return AppRepository.inPaymentTransaction(database, connection -> {
            String payer;
            long reviewer;
            try (var query = connection.prepareStatement("""
                    SELECT u.display_name, a.id
                    FROM charges c JOIN app_users u ON u.apartment_id = c.apartment_id
                    JOIN app_users a ON a.role = 'ACCOUNTANT' AND a.active
                    WHERE @@hostname = 'bluemoon-demo-mysql' AND DATABASE() = 'bluemoon'
                      AND c.id = ? AND u.id = ? AND u.active AND u.role = 'RESIDENT'
                    ORDER BY a.id LIMIT 1 FOR SHARE OF u, a
                    """)) {
                query.setLong(1, chargeId);
                query.setLong(2, residentId);
                try (var row = query.executeQuery()) {
                    if (!row.next()) throw new SecurityException("Không thể tự xác nhận khoản thu này.");
                    payer = row.getString(1);
                    reviewer = row.getLong(2);
                }
            }
            // Reuse an existing statement instead of recording the same transfer twice.
            try (var query = connection.prepareStatement("""
                    SELECT id, amount FROM transfer_submissions WHERE charge_id = ? AND status = 'PENDING'
                    """)) {
                query.setLong(1, chargeId);
                try (var row = query.executeQuery()) {
                    if (row.next()) {
                        long id = row.getLong(1);
                        if (row.getBigDecimal(2).compareTo(expectedBalance) != 0 || row.next()) {
                            throw new IllegalStateException("Khoản thu đang chờ kế toán đối soát.");
                        }
                        var match = BankTransactionRepository.suggestions(connection).report(id);
                        if (match == null) throw new IllegalStateException("Khoản thu đang chờ kế toán đối soát.");
                        return confirm(connection, reviewer, id, match.transactionId(), expectedBalance);
                    }
                }
            }
            String reference = "QR-" + java.util.UUID.randomUUID();
            AppRepository.lockReference(connection, reference);
            long payment = AppRepository.postPayment(connection, chargeId, expectedBalance, payer, today,
                    PaymentMethod.BANK_TRANSFER, reference, "Xác nhận tự động qua QR", reviewer, expectedBalance).id();
            try (var insert = connection.prepareStatement("""
                    INSERT INTO transfer_submissions(charge_id, submitted_by, payer_name, transferred_on, amount,
                        reference, status, reviewed_at, reviewed_by, payment_id)
                    VALUES (?, ?, ?, ?, ?, ?, 'CONFIRMED', CURRENT_TIMESTAMP, ?, ?)
                    """)) {
                insert.setLong(1, chargeId);
                insert.setLong(2, residentId);
                insert.setString(3, payer);
                insert.setObject(4, today);
                insert.setBigDecimal(5, expectedBalance);
                insert.setString(6, reference);
                insert.setLong(7, reviewer);
                insert.setLong(8, payment);
                insert.executeUpdate();
            }
            return payment;
        });
    }

    public List<TransferSubmission> list(AppUser user) throws SQLException {
        var rows = new ArrayList<TransferSubmission>();
        try (var connection = database.openConnection(); var query = connection.prepareStatement(VIEW)) {
            query.setLong(1, user.id());
            var suggestions = user.role() == Role.ACCOUNTANT
                    ? BankTransactionRepository.suggestions(connection) : null;
            try (var result = query.executeQuery()) {
                while (result.next()) {
                    rows.add(new TransferSubmission(result.getLong("id"), result.getString("code"),
                            result.getString("name"), result.getString("period"), result.getString("payer_name"),
                            result.getObject("transferred_on", LocalDate.class), result.getBigDecimal("amount"),
                            result.getString("reference"), Status.valueOf(result.getString("status")),
                            result.getString("review_note"), result.getObject("payment_id", Long.class),
                            suggestions == null || result.getObject("payment_id") != null ? null
                                    : suggestions.reports.get(result.getLong("id")), result.getBigDecimal("balance")));
                }
            }
        }
        return rows;
    }

    public void submit(long residentId, long chargeId, BigDecimal amount, String payerName, LocalDate transferredOn,
                       String reference) throws SQLException {
        AppRepository.inPaymentTransaction(database, connection -> {
            AppRepository.lockReference(connection, reference);
            String eligible = """
                    SELECT c.amount - %s AS balance
                    FROM charges c
                    JOIN app_users u ON u.apartment_id = c.apartment_id
                    WHERE u.id = ? AND u.active = TRUE AND u.role = 'RESIDENT' AND c.id = ?
                    FOR UPDATE
                    """.formatted(AppRepository.chargePaidSql("c.id"));
            try (var query = connection.prepareStatement(eligible)) {
                query.setLong(1, residentId);
                query.setLong(2, chargeId);
                try (var result = query.executeQuery()) {
                    if (!result.next()) throw new SecurityException("Bạn chỉ có thể báo chuyển khoản cho khoản thu của căn hộ mình.");
                    if (result.getBigDecimal("balance").signum() <= 0) {
                        throw new IllegalArgumentException("Khoản thu này không còn dư nợ.");
                    }
                }
            }
            AppRepository.requireUnpostedReference(connection, reference);
            PeriodLock.requireOpenCharge(connection, chargeId);
            PeriodLock.requireOpen(connection, transferredOn);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO transfer_submissions(charge_id, submitted_by, payer_name, transferred_on, amount, reference)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """)) {
                insert.setLong(1, chargeId);
                insert.setLong(2, residentId);
                insert.setString(3, payerName);
                insert.setObject(4, transferredOn);
                insert.setBigDecimal(5, amount);
                insert.setString(6, reference);
                try {
                    insert.executeUpdate();
                } catch (SQLException exception) {
                    if (exception.getErrorCode() == 1062) {
                        throw new IllegalArgumentException("Mã giao dịch đã được gửi cho khoản thu này.", exception);
                    }
                    throw exception;
                }
            }
            return null;
        });
    }

    public long confirm(long reviewerId, long submissionId, Long transactionId, BigDecimal expectedBalance) throws SQLException {
        if (expectedBalance == null || expectedBalance.signum() < 0) {
            throw new IllegalArgumentException("Hãy kiểm tra lại dư nợ trước khi xác nhận.");
        }
        return AppRepository.inPaymentTransaction(database, connection ->
                confirm(connection, reviewerId, submissionId, transactionId, expectedBalance));
    }

    static long confirm(Connection connection, long reviewerId, long submissionId, Long transactionId,
                        BigDecimal expectedBalance) throws SQLException {
        var suggestion = BankTransactionRepository.suggestions(connection).report(submissionId);
        // Lock both codes in the same order as a batch import, then recheck the pair under the charge lock.
        try (var query = connection.prepareStatement("SELECT reference FROM transfer_submissions WHERE id = ?")) {
            query.setLong(1, submissionId);
            try (var row = query.executeQuery()) {
                if (!row.next()) throw new IllegalArgumentException("Không tìm thấy yêu cầu chờ xác nhận.");
                String reference = row.getString(1);
                if (suggestion == null) AppRepository.lockReference(connection, reference);
                else {
                    for (String code : java.util.stream.Stream.of(reference, suggestion.bankReference())
                            .sorted(String.CASE_INSENSITIVE_ORDER).distinct().toList()) AppRepository.lockReference(connection, code);
                }
            }
        }
        try (var query = connection.prepareStatement("""
                SELECT s.charge_id, s.payer_name, s.transferred_on, s.amount, s.reference, s.status, s.payment_id,
                       b.id AS transaction_id
                FROM transfer_submissions s LEFT JOIN bank_transactions b ON b.payment_id = s.payment_id
                JOIN app_users reviewer ON reviewer.id = ? AND reviewer.active = TRUE AND reviewer.role = 'ACCOUNTANT'
                WHERE s.id = ? FOR UPDATE OF s FOR SHARE OF reviewer
                """)) {
            query.setLong(1, reviewerId);
            query.setLong(2, submissionId);
            try (ResultSet result = query.executeQuery()) {
                if (!result.next()) throw new IllegalArgumentException("Không tìm thấy yêu cầu chờ xác nhận.");
                Status status = Status.valueOf(result.getString("status"));
                if (status == Status.CONFIRMED && (transactionId == null || result.getLong("transaction_id") == transactionId)) {
                    return result.getLong("payment_id");
                }
                if (status == Status.REJECTED || (transactionId != null && (suggestion == null || suggestion.transactionId() != transactionId))
                        || (suggestion != null && !java.util.Objects.equals(suggestion.paymentId(), result.getObject("payment_id", Long.class)))) {
                    throw new IllegalArgumentException("Yêu cầu đã thay đổi. Hãy kiểm tra lại.");
                }
                long charge = result.getLong("charge_id");
                AppRepository.lockChargeLedger(connection, charge);
                long payment;
                if (suggestion != null) {
                    payment = BankTransactionRepository.confirmTransfer(connection, suggestion, reviewerId, expectedBalance);
                    if (status == Status.CONFIRMED) return payment;
                } else {
                    if (BankTransactionRepository.suggestions(connection).report(submissionId) != null) {
                        throw new IllegalArgumentException("Đã có sao kê mới. Hãy kiểm tra lại.");
                    }
                    BankTransactionRepository.requireOutsideStatement(connection, result.getString("reference"));
                    payment = AppRepository.postPayment(connection, charge, result.getBigDecimal("amount"), result.getString("payer_name"),
                            result.getObject("transferred_on", LocalDate.class), PaymentMethod.BANK_TRANSFER,
                            result.getString("reference"), "Đối chiếu chuyển khoản cư dân", reviewerId, expectedBalance).id();
                }
                try (var update = connection.prepareStatement("""
                        UPDATE transfer_submissions SET status = 'CONFIRMED', reviewed_at = CURRENT_TIMESTAMP,
                            reviewed_by = ?, payment_id = ? WHERE id = ? AND status = 'PENDING'
                        """)) {
                    update.setLong(1, reviewerId);
                    update.setLong(2, payment);
                    update.setLong(3, submissionId);
                    if (update.executeUpdate() != 1) throw new SQLException("Trạng thái yêu cầu đã thay đổi.");
                }
                return payment;
            }
        }
    }

    public void reject(long reviewerId, long submissionId, String reason) throws SQLException {
        String sql = """
                UPDATE transfer_submissions s
                JOIN app_users reviewer ON reviewer.id = ? AND reviewer.active = TRUE AND reviewer.role = 'ACCOUNTANT'
                SET s.status = 'REJECTED', s.reviewed_at = CURRENT_TIMESTAMP, s.reviewed_by = reviewer.id, s.review_note = ?
                WHERE s.id = ? AND s.status = 'PENDING'
                """;
        try (Connection connection = database.openConnection(); var update = connection.prepareStatement(sql)) {
            update.setLong(1, reviewerId);
            update.setString(2, reason);
            update.setLong(3, submissionId);
            if (update.executeUpdate() != 1) throw new IllegalArgumentException("Yêu cầu không còn chờ xác nhận.");
        }
    }
}
