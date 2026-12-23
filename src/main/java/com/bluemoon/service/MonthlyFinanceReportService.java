package com.bluemoon.service;

import static com.bluemoon.model.Domain.VIETNAM;
import com.bluemoon.dao.AppRepository;
import com.bluemoon.dao.ExpenseRepository;
import com.bluemoon.model.Domain.AppUser;
import com.bluemoon.model.Domain.BillingPeriod;
import com.bluemoon.model.Domain.ChargeSummary;
import com.bluemoon.model.Domain.ContributionRecord;
import com.bluemoon.model.Domain.FeeCash;
import com.bluemoon.model.Domain.PaymentRecord;
import com.bluemoon.model.Domain.Role;
import com.bluemoon.model.Expense;
import com.bluemoon.model.MonthlyFinanceReport;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class MonthlyFinanceReportService {
    private final AppRepository repository;
    private final ExpenseRepository expenses;

    public MonthlyFinanceReportService(AppRepository repository, ExpenseRepository expenses) {
        this.repository = repository;
        this.expenses = expenses;
    }

    public List<BillingPeriod> periods(AppUser user) throws SQLException {
        AccessRules.requireAnyRole(user, Role.ADMIN, Role.ACCOUNTANT);
        return repository.listBillingPeriods();
    }

    public List<YearMonth> months(AppUser user) throws SQLException {
        YearMonth latest = YearMonth.now(VIETNAM);
        for (BillingPeriod period : periods(user)) {
            YearMonth issued = YearMonth.of(period.year(), period.month());
            if (issued.isAfter(latest)) latest = issued;
        }
        List<YearMonth> months = new ArrayList<>();
        for (int offset = 0; offset < 12; offset++) months.add(latest.minusMonths(offset));
        return months;
    }

    public MonthlyFinanceReport report(AppUser user, YearMonth month) throws SQLException {
        AccessRules.requireAnyRole(user, Role.ADMIN, Role.ACCOUNTANT);
        if (month == null) throw new IllegalArgumentException("Chọn tháng cần xem báo cáo.");
        BillingPeriod period = repository.listBillingPeriods().stream()
                .filter(item -> item.year() == month.getYear() && item.month() == month.getMonthValue())
                .findFirst().orElse(null);
        List<ChargeSummary> charges = period == null ? List.of() : repository.listCharges(period.id(), "");
        Map<String, String> cashLabels = new LinkedHashMap<>();
        Map<String, BigDecimal> cashByFee = new LinkedHashMap<>();
        for (FeeCash cash : repository.paymentCashByFeeForMonth(month)) {
            String key = feeKey(cash.feeTypeId(), cash.feeName());
            cashLabels.put(key, feeLabel(cash.feeCode(), cash.feeName()));
            cashByFee.merge(key, cash.amount(), BigDecimal::add);
        }
        Map<String, String> contributionLabels = new LinkedHashMap<>();
        Map<String, BigDecimal> contributionsByFund = new LinkedHashMap<>();
        for (ContributionRecord record : repository.listContributions()) {
            if (!YearMonth.from(record.receivedOn()).equals(month)) continue;
            String key = feeKey(record.feeTypeId(), record.feeName());
            contributionLabels.put(key, feeLabel(record.feeCode(), record.feeName()));
            contributionsByFund.merge(key, record.amount(), BigDecimal::add);
        }
        return build(month, charges, cashLabels, cashByFee, contributionLabels, contributionsByFund,
                expenses.listExpenses(month.atDay(1), month.atEndOfMonth()));
    }

    static MonthlyFinanceReport summarize(YearMonth month, List<ChargeSummary> charges,
                                          List<PaymentRecord> payments, List<ContributionRecord> contributions,
                                          List<Expense> expenses) {
        Map<String, String> cashLabels = new LinkedHashMap<>();
        Map<String, BigDecimal> cashByFee = new LinkedHashMap<>();
        payments.stream().filter(payment -> YearMonth.from(payment.paidAt()).equals(month))
                .forEach(payment -> {
                    String key = feeKey(payment.feeTypeId(), payment.feeName());
                    cashLabels.put(key, feeLabel(payment.feeCode(), payment.feeName()));
                    cashByFee.merge(key, payment.amount(), BigDecimal::add);
                });
        Map<String, String> contributionLabels = new LinkedHashMap<>();
        Map<String, BigDecimal> contributionsByFund = new LinkedHashMap<>();
        contributions.stream().filter(record -> YearMonth.from(record.receivedOn()).equals(month))
                .forEach(record -> {
                    String key = feeKey(record.feeTypeId(), record.feeName());
                    contributionLabels.put(key, feeLabel(record.feeCode(), record.feeName()));
                    contributionsByFund.merge(key, record.amount(), BigDecimal::add);
                });
        return build(month, charges, cashLabels, cashByFee, contributionLabels, contributionsByFund, expenses);
    }

    private static MonthlyFinanceReport build(YearMonth month, List<ChargeSummary> charges,
                                              Map<String, String> cashLabels, Map<String, BigDecimal> cashByFee,
                                              Map<String, String> contributionLabels,
                                              Map<String, BigDecimal> contributionsByFund,
                                              List<Expense> expenses) {
        Map<String, BigDecimal> expensesByCategory = new TreeMap<>();
        expenses.stream().filter(expense -> YearMonth.from(expense.date()).equals(month))
                .forEach(expense -> expensesByCategory.merge(expense.category(), expense.amount(), BigDecimal::add));
        Map<String, String> feeLabels = new LinkedHashMap<>();
        Map<String, BigDecimal> dueByFee = new LinkedHashMap<>();
        Map<String, BigDecimal> recoveredByFee = new LinkedHashMap<>();
        // Preserve ledger order, but never merge different apartments that reused a snapshot code.
        Map<Long, MonthlyFinanceReport.UnitDebt> byUnit = new LinkedHashMap<>();
        for (ChargeSummary charge : charges) {
            byUnit.merge(charge.apartmentId(), new MonthlyFinanceReport.UnitDebt(charge.apartmentCode(), charge.amount(), charge.paid()),
                    (a, b) -> new MonthlyFinanceReport.UnitDebt(a.code(), a.due().add(b.due()), a.recovered().add(b.recovered())));
            String key = feeKey(charge.feeTypeId(), charge.feeName());
            feeLabels.put(key, feeLabel(charge.feeCode(), charge.feeName()));
            dueByFee.merge(key, charge.amount(), BigDecimal::add);
            recoveredByFee.merge(key, charge.paid(), BigDecimal::add);
        }

        List<MonthlyFinanceReport.Detail> details = new ArrayList<>();
        cashByFee.forEach((key, amount) -> details.add(new MonthlyFinanceReport.Detail(
                "Thu phí", cashLabels.getOrDefault(key, key), amount, null, null, null)));
        contributionsByFund.forEach((key, amount) -> details.add(new MonthlyFinanceReport.Detail(
                "Đóng góp", contributionLabels.getOrDefault(key, key), amount, null, null, null)));
        expensesByCategory.forEach((name, amount) -> details.add(new MonthlyFinanceReport.Detail(
                "Chi phí", name, null, amount, null, null)));
        dueByFee.forEach((key, amount) -> details.add(new MonthlyFinanceReport.Detail(
                "Công nợ", feeLabels.getOrDefault(key, key), null, null, amount, recoveredByFee.get(key))));
        return new MonthlyFinanceReport(total(cashByFee), total(expensesByCategory), total(contributionsByFund),
                total(dueByFee), total(recoveredByFee), details, List.copyOf(byUnit.values()));
    }

    private static String feeKey(long feeTypeId, String feeName) {
        return feeTypeId > 0 ? "id:" + feeTypeId : "name:" + feeName;
    }

    private static String feeLabel(String feeCode, String feeName) {
        return feeCode == null || feeCode.isBlank() ? feeName : feeCode + " - " + feeName;
    }

    private static BigDecimal total(Map<String, BigDecimal> amounts) {
        return amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
