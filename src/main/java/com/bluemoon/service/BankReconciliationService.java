package com.bluemoon.service;

import static com.bluemoon.model.Domain.VIETNAM;
import com.bluemoon.dao.AppRepository;
import com.bluemoon.dao.BankTransactionRepository;
import com.bluemoon.model.BankTransaction;
import com.bluemoon.model.BankTransaction.Input;
import com.bluemoon.model.BankVariance;
import com.bluemoon.model.Domain.AppUser;
import com.bluemoon.model.Domain.Role;

import org.apache.commons.csv.CSVFormat;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

public final class BankReconciliationService {
    private static final List<String> STATEMENT_HEADER = List.of("reference", "date", "amount", "payer", "description");
    private static final int MAX_ROWS = 2_000;
    private final BankTransactionRepository repository;

    public static final int MAX_STATEMENT_BYTES = 5 * 1024 * 1024;

    public BankReconciliationService(BankTransactionRepository repository) {
        this.repository = repository;
    }

    public List<BankTransaction> list(AppUser user) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        return repository.list();
    }

    public AppRepository.Page<BankTransaction> page(AppUser user, boolean pending, int index, int size) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        return repository.page(pending, new AppRepository.PageRequest(index, size));
    }

    public int importStatement(AppUser user, Path source) throws IOException, SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (Files.size(source) > MAX_STATEMENT_BYTES) {
            throw new IllegalArgumentException("Tệp sao kê phải nhỏ hơn hoặc bằng 5 MB.");
        }
        try (var reader = Files.newBufferedReader(source)) {
            reader.mark(1);
            if (reader.read() != '﻿') reader.reset();
            return repository.importRows(readStatement(reader), user.id());
        }
    }

    static List<Input> readStatement(Reader source) throws IOException {
        var format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).get();
        try (var parser = format.parse(source)) {
            if (!STATEMENT_HEADER.equals(parser.getHeaderNames())) {
                throw new IllegalArgumentException("Tiêu đề CSV phải là " + String.join(",", STATEMENT_HEADER));
            }
            var rows = new ArrayList<Input>();
            var errors = new ArrayList<String>();
            for (var record : parser) {
                long index = record.getRecordNumber();
                if (index > MAX_ROWS) throw new IllegalArgumentException("Mỗi lần nhập tối đa 2.000 giao dịch.");
                if (!record.isConsistent()) {
                    errors.add("Giao dịch số " + index + " phải có 5 cột.");
                    continue;
                }
                try {
                    String amount = record.get("amount").strip();
                    if (!amount.matches("[0-9]{1,15}")) throw new NumberFormatException();
                    rows.add(validate(new Input(record.get("reference"), LocalDate.parse(record.get("date").strip()),
                            new BigDecimal(amount), record.get("payer"), record.get("description"))));
                } catch (java.time.format.DateTimeParseException | NumberFormatException exception) {
                    errors.add("Giao dịch số " + index + " phải dùng ngày YYYY-MM-DD và số tiền nguyên VND.");
                } catch (IllegalArgumentException exception) {
                    errors.add("Giao dịch số " + index + " — " + exception.getMessage());
                }
            }
            if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("\n", errors));
            if (rows.isEmpty()) throw new IllegalArgumentException("Sao kê không có giao dịch.");
            return rows;
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    public int importRows(AppUser user, List<Input> rows) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (rows == null || rows.isEmpty()) throw new IllegalArgumentException("Sao kê không có giao dịch.");
        var validated = new ArrayList<Input>(rows.size());
        var errors = new ArrayList<String>();
        for (int i = 0; i < rows.size(); i++) {
            try {
                validated.add(validate(rows.get(i)));
            } catch (IllegalArgumentException exception) {
                errors.add("Giao dịch số " + (i + 1) + " — " + exception.getMessage());
            }
        }
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("\n", errors));
        return repository.importRows(validated, user.id());
    }

    public BankVariance variance(AppUser user, YearMonth month) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (month == null || month.isBefore(YearMonth.of(1970, 1)) || month.isAfter(YearMonth.now(VIETNAM))) {
            throw new IllegalArgumentException("Hãy chọn tháng hợp lệ để kiểm tra chênh lệch.");
        }
        return repository.variance(month);
    }

    public long matchContribution(AppUser user, long transactionId) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (transactionId <= 0) throw new IllegalArgumentException("Hãy chọn giao dịch cần ghép đóng góp.");
        return repository.matchContribution(transactionId, user.id());
    }

    public long linkReceipt(AppUser user, long transactionId, long receipt) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (transactionId <= 0 || receipt <= 0) throw new IllegalArgumentException("Hãy chọn giao dịch và phiếu thu.");
        return repository.linkReceipt(transactionId, receipt, user.id());
    }

    public long match(AppUser user, long transactionId, long chargeId, BigDecimal expectedBalance) throws SQLException {
        return match(user, transactionId, chargeId, expectedBalance, false);
    }

    public long match(AppUser user, long transactionId, long chargeId, BigDecimal expectedBalance, boolean separate) throws SQLException {
        AccessRules.requireRole(user, Role.ACCOUNTANT);
        if (transactionId <= 0 || chargeId <= 0 || expectedBalance == null || expectedBalance.signum() < 0) {
            throw new IllegalArgumentException("Hãy chọn giao dịch và khoản phải thu cần đối chiếu.");
        }
        return repository.match(transactionId, chargeId, expectedBalance, user.id(), separate);
    }

    private static Input validate(Input row) {
        if (row == null) throw new IllegalArgumentException("Thiếu thông tin giao dịch.");
        BillingRules.validatePaymentAmount(row.amount());
        String reference = text(row.reference());
        if (reference.isEmpty() || reference.length() > 120) {
            throw new IllegalArgumentException("Mã giao dịch ngân hàng phải có từ 1 đến 120 ký tự.");
        }
        String payer = text(row.payer());
        if (payer.isEmpty() || payer.length() > 50) {
            throw new IllegalArgumentException("Tên người chuyển khoản phải có từ 1 đến 50 ký tự.");
        }
        String description = text(row.description());
        if (description.length() > 500) throw new IllegalArgumentException("Nội dung chuyển khoản tối đa 500 ký tự.");
        if (row.date() == null || row.date().isBefore(LocalDate.of(1970, 1, 2)) || row.date().isAfter(LocalDate.now(VIETNAM))) {
            throw new IllegalArgumentException("Ngày giao dịch chưa hợp lệ.");
        }
        return new Input(reference, row.date(), row.amount(), payer, description);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }
}
