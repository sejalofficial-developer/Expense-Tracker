package com.expensetracker.service;

import com.expensetracker.model.Expense;
import com.expensetracker.model.Income;
import com.expensetracker.model.Transaction;
import com.expensetracker.util.FileHandler;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Manages all business logic for transactions and monthly budgets using an ArrayList.
 *
 * Responsibilities:
 * - Adding, editing, deleting, and retrieving transactions
 * - Filtering by type, category, or month
 * - Computing financial summary (total income, total expenses, net balance)
 * - Managing monthly budget limits with 80% warning / 100% exceeded alerts
 * - Exporting formatted monthly summary reports to .txt files
 * - Auto-loading from and auto-saving to CSV via FileHandler
 */
public class TransactionManager {
    public static final double BUDGET_WARNING_THRESHOLD = 80.0;

    private final List<Transaction> transactions;
    private final Map<YearMonth, Double> monthlyBudgets;
    private final FileHandler fileHandler;
    private int nextId;

    public TransactionManager(FileHandler fileHandler) {
        this.transactions = new ArrayList<>();
        this.monthlyBudgets = new TreeMap<>();
        this.fileHandler = fileHandler;
        this.nextId = 1;
    }

    /**
     * Loads saved transactions and monthly budgets from disk, and updates nextId
     * to prevent ID collisions.
     *
     * @return the number of transactions loaded
     */
    public int loadTransactions() {
        transactions.clear();
        monthlyBudgets.clear();
        nextId = 1;

        List<Transaction> loaded = fileHandler.loadTransactions();
        for (Transaction t : loaded) {
            // Guard against manually edited CSV files with duplicate IDs
            if (findById(t.getId()) != null) {
                System.err.println("Warning: Skipping duplicate transaction ID #" + t.getId() + ".");
                continue;
            }
            transactions.add(t);
            if (t.getId() >= nextId) {
                nextId = t.getId() + 1;
            }
        }

        monthlyBudgets.putAll(fileHandler.loadBudgets());
        return transactions.size();
    }

    /**
     * Saves the current list of transactions to the CSV file.
     */
    public void saveTransactions() throws IOException {
        fileHandler.saveTransactions(transactions);
    }

    public Transaction addIncome(double amount, String category, LocalDate date, String note)
            throws IOException {
        Transaction income = new Income(nextId, amount, category, date, note);
        return addAndSave(income);
    }

    public Transaction addExpense(double amount, String category, LocalDate date, String note)
            throws IOException {
        Transaction expense = new Expense(nextId, amount, category, date, note);
        return addAndSave(expense);
    }

    private Transaction addAndSave(Transaction transaction) throws IOException {
        transactions.add(transaction);
        try {
            saveTransactions();
            nextId++;
            return transaction;
        } catch (IOException e) {
            // Keep in-memory state consistent with disk if saving fails
            transactions.remove(transaction);
            throw e;
        }
    }

    /**
     * Returns a defensive copy of all transactions sorted by date (newest first), then ID.
     */
    public List<Transaction> getAllTransactions() {
        List<Transaction> copy = new ArrayList<>(transactions);
        copy.sort(Comparator.comparing(Transaction::getDate)
                .thenComparingInt(Transaction::getId)
                .reversed());
        return copy;
    }

    /**
     * Finds a transaction by its unique ID, or returns null if not found.
     */
    public Transaction findById(int id) {
        for (Transaction t : transactions) {
            if (t.getId() == id) {
                return t;
            }
        }
        return null;
    }

    /**
     * Edits an existing transaction by ID (including optional type change between
     * INCOME and EXPENSE) and auto-saves changes to the CSV file.
     *
     * @return the updated Transaction, or null if no transaction exists with the given ID
     */
    public Transaction editTransaction(int id, String newType, double newAmount,
                                       String newCategory, LocalDate newDate, String newNote)
            throws IOException {
        int index = findIndexById(id);
        if (index == -1) {
            return null;
        }

        Transaction oldTransaction = transactions.get(index);
        Transaction updated = createTransaction(id, newType, newAmount, newCategory, newDate, newNote);

        transactions.set(index, updated);
        try {
            saveTransactions();
            return updated;
        } catch (IOException e) {
            // Roll back on save failure
            transactions.set(index, oldTransaction);
            throw e;
        }
    }

    /**
     * Deletes a transaction by ID and auto-saves changes to the CSV file.
     *
     * @return true if a transaction was found and deleted, false otherwise
     */
    public boolean deleteTransaction(int id) throws IOException {
        int index = findIndexById(id);
        if (index == -1) {
            return false;
        }

        Transaction removed = transactions.remove(index);
        try {
            saveTransactions();
            return true;
        } catch (IOException e) {
            // Roll back on save failure
            transactions.add(index, removed);
            throw e;
        }
    }

    /**
     * Filters transactions by type ("INCOME" or "EXPENSE"), case-insensitively.
     */
    public List<Transaction> filterByType(String type) {
        List<Transaction> result = new ArrayList<>();
        for (Transaction t : getAllTransactions()) {
            if (t.getType().equalsIgnoreCase(type.trim())) {
                result.add(t);
            }
        }
        return result;
    }

    /**
     * Filters transactions by category (case-insensitive exact match).
     */
    public List<Transaction> filterByCategory(String category) {
        List<Transaction> result = new ArrayList<>();
        String target = category.trim();
        for (Transaction t : getAllTransactions()) {
            if (t.getCategory().equalsIgnoreCase(target)) {
                result.add(t);
            }
        }
        return result;
    }

    /**
     * Filters transactions occurring within the specified year and month.
     */
    public List<Transaction> filterByMonth(YearMonth month) {
        List<Transaction> result = new ArrayList<>();
        for (Transaction t : getAllTransactions()) {
            if (YearMonth.from(t.getDate()).equals(month)) {
                result.add(t);
            }
        }
        return result;
    }

    /**
     * Calculates total income using polymorphism (getSignedAmount() > 0).
     */
    public double getTotalIncome() {
        double total = 0.0;
        for (Transaction t : transactions) {
            double signed = t.getSignedAmount();
            if (signed > 0) {
                total += signed;
            }
        }
        return total;
    }

    /**
     * Calculates total expenses as a positive number using polymorphism (getSignedAmount() < 0).
     */
    public double getTotalExpenses() {
        double total = 0.0;
        for (Transaction t : transactions) {
            double signed = t.getSignedAmount();
            if (signed < 0) {
                total += Math.abs(signed);
            }
        }
        return total;
    }

    /**
     * Calculates net balance directly by summing polymorphic getSignedAmount() values.
     */
    public double getNetBalance() {
        double balance = 0.0;
        for (Transaction t : transactions) {
            balance += t.getSignedAmount();
        }
        return balance;
    }

    // -------------------------------------------------------------------------
    // Monthly Budget & Alert Methods
    // -------------------------------------------------------------------------

    /**
     * Sets or updates the spending budget limit for a given month and saves to disk.
     */
    public void setMonthlyBudget(YearMonth month, double limit) throws IOException {
        if (month == null) {
            throw new IllegalArgumentException("Month cannot be null.");
        }
        if (!Double.isFinite(limit) || limit <= 0) {
            throw new IllegalArgumentException("Budget limit must be a positive number.");
        }

        Double previous = monthlyBudgets.put(month, limit);
        try {
            fileHandler.saveBudgets(monthlyBudgets);
        } catch (IOException e) {
            if (previous == null) {
                monthlyBudgets.remove(month);
            } else {
                monthlyBudgets.put(month, previous);
            }
            throw e;
        }
    }

    /**
     * Removes the budget limit for the given month and saves to disk.
     *
     * @return true if a budget existed and was removed, false otherwise
     */
    public boolean clearMonthlyBudget(YearMonth month) throws IOException {
        Double previous = monthlyBudgets.remove(month);
        if (previous == null) {
            return false;
        }

        try {
            fileHandler.saveBudgets(monthlyBudgets);
            return true;
        } catch (IOException e) {
            monthlyBudgets.put(month, previous);
            throw e;
        }
    }

    public Double getMonthlyBudget(YearMonth month) {
        return monthlyBudgets.get(month);
    }

    public double getMonthlyIncome(YearMonth month) {
        double total = 0.0;
        for (Transaction t : filterByMonth(month)) {
            double signed = t.getSignedAmount();
            if (signed > 0) {
                total += signed;
            }
        }
        return total;
    }

    public double getMonthlyExpenses(YearMonth month) {
        double total = 0.0;
        for (Transaction t : filterByMonth(month)) {
            double signed = t.getSignedAmount();
            if (signed < 0) {
                total += Math.abs(signed);
            }
        }
        return total;
    }

    public double getBudgetUsagePercent(YearMonth month) {
        Double limit = getMonthlyBudget(month);
        if (limit == null || limit <= 0) {
            return 0.0;
        }
        return (getMonthlyExpenses(month) / limit) * 100.0;
    }

    /**
     * Returns "NONE", "OK", "WARNING" (>= 80%), or "EXCEEDED" (>= 100%).
     */
    public String getBudgetStatus(YearMonth month) {
        Double limit = getMonthlyBudget(month);
        if (limit == null) {
            return "NONE";
        }
        double percent = getBudgetUsagePercent(month);
        if (percent >= 100.0) {
            return "EXCEEDED";
        }
        if (percent >= BUDGET_WARNING_THRESHOLD) {
            return "WARNING";
        }
        return "OK";
    }

    /**
     * Returns a user-facing alert message when expenses cross 80% or 100% of the
     * monthly budget, or null when no alert is triggered.
     */
    public String getBudgetAlert(YearMonth month) {
        Double limit = getMonthlyBudget(month);
        if (limit == null) {
            return null;
        }
        double spent = getMonthlyExpenses(month);
        double percent = (spent / limit) * 100.0;

        if (percent >= 100.0) {
            return String.format(Locale.US,
                    "ALERT: %s budget EXCEEDED! Spent %.2f of %.2f (%.1f%% - over by %.2f).",
                    month, spent, limit, percent, spent - limit);
        }
        if (percent >= BUDGET_WARNING_THRESHOLD) {
            return String.format(Locale.US,
                    "WARNING: %s expenses have reached %.1f%% of your budget (%.2f of %.2f; %.2f remaining).",
                    month, percent, spent, limit, limit - spent);
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Monthly Summary Report Export (.txt)
    // -------------------------------------------------------------------------

    /**
     * Builds a formatted plain-text summary report for the specified month.
     */
    public String generateMonthlyReport(YearMonth month) {
        List<Transaction> monthList = filterByMonth(month);
        double income = 0.0;
        double expenses = 0.0;
        Map<String, Double> expensesByCategory = new LinkedHashMap<>();

        for (Transaction t : monthList) {
            double signed = t.getSignedAmount();
            if (signed > 0) {
                income += signed;
            } else {
                double abs = Math.abs(signed);
                expenses += abs;
                expensesByCategory.put(
                        t.getCategory(),
                        expensesByCategory.getOrDefault(t.getCategory(), 0.0) + abs
                );
            }
        }

        double net = income - expenses;
        Double budget = getMonthlyBudget(month);
        String ls = System.lineSeparator();
        StringBuilder sb = new StringBuilder();

        sb.append("================================================================================").append(ls);
        sb.append("                     EXPENSE TRACKER - MONTHLY REPORT                           ").append(ls);
        sb.append("================================================================================").append(ls);
        sb.append("Month          : ").append(month).append(ls);
        sb.append("Generated On   : ").append(LocalDate.now()).append(ls);
        sb.append("Transactions   : ").append(monthList.size()).append(ls);
        sb.append("--------------------------------------------------------------------------------").append(ls);
        sb.append(String.format(Locale.US, "Total Income   : %12.2f%s", income, ls));
        sb.append(String.format(Locale.US, "Total Expenses : %12.2f%s", expenses, ls));
        sb.append(String.format(Locale.US, "Net Balance    : %12.2f%s", net, ls));

        if (budget != null) {
            double percent = (expenses / budget) * 100.0;
            sb.append("--------------------------------------------------------------------------------").append(ls);
            sb.append(String.format(Locale.US, "Monthly Budget : %12.2f (%.1f%% used - %s)%s",
                    budget, percent, getBudgetStatus(month), ls));
            String alert = getBudgetAlert(month);
            if (alert != null) {
                sb.append(alert).append(ls);
            }
        }

        sb.append("--------------------------------------------------------------------------------").append(ls);
        sb.append("EXPENSE BREAKDOWN BY CATEGORY").append(ls);
        if (expensesByCategory.isEmpty()) {
            sb.append("  (No expenses recorded for this month.)").append(ls);
        } else {
            for (Map.Entry<String, Double> entry : expensesByCategory.entrySet()) {
                double share = (expenses > 0) ? (entry.getValue() / expenses) * 100.0 : 0.0;
                sb.append(String.format(Locale.US, "  %-20s : %10.2f (%.1f%%)%s",
                        entry.getKey(), entry.getValue(), share, ls));
            }
        }

        sb.append("--------------------------------------------------------------------------------").append(ls);
        sb.append("TRANSACTIONS").append(ls);
        if (monthList.isEmpty()) {
            sb.append("  (No transactions recorded for this month.)").append(ls);
        } else {
            sb.append(String.format("%-6s %-8s %11s  %-16s %-10s %s%s",
                    "ID", "TYPE", "AMOUNT", "CATEGORY", "DATE", "NOTE", ls));
            sb.append("------ -------- -----------  ---------------- ---------- ------------------------").append(ls);
            for (Transaction t : monthList) {
                sb.append(String.format(Locale.US, "#%-5d %-8s %11.2f  %-16s %-10s %s%s",
                        t.getId(),
                        t.getType(),
                        t.getAmount(),
                        t.getCategory(),
                        t.getDate(),
                        t.getNote().isEmpty() ? "-" : t.getNote(),
                        ls));
            }
        }
        sb.append("================================================================================").append(ls);
        return sb.toString();
    }

    /**
     * Generates and exports the monthly summary report to a .txt file.
     *
     * @return the absolute path of the exported report file
     */
    public Path exportMonthlyReport(YearMonth month, String fileName) throws IOException {
        String target = (fileName == null || fileName.trim().isEmpty())
                ? "report-" + month + ".txt"
                : fileName.trim();
        if (!target.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            target = target + ".txt";
        }
        String report = generateMonthlyReport(month);
        return fileHandler.writeTextReport(target, report);
    }

    private int findIndexById(int id) {
        for (int i = 0; i < transactions.size(); i++) {
            if (transactions.get(i).getId() == id) {
                return i;
            }
        }
        return -1;
    }

    private Transaction createTransaction(int id, String type, double amount,
                                          String category, LocalDate date, String note) {
        if (Income.TYPE.equalsIgnoreCase(type.trim())) {
            return new Income(id, amount, category, date, note);
        } else if (Expense.TYPE.equalsIgnoreCase(type.trim())) {
            return new Expense(id, amount, category, date, note);
        }
        throw new IllegalArgumentException("Type must be INCOME or EXPENSE.");
    }
}
