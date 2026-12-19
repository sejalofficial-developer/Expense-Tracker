package com.expensetracker;

import com.expensetracker.model.Expense;
import com.expensetracker.model.Income;
import com.expensetracker.model.Transaction;
import com.expensetracker.service.TransactionManager;
import com.expensetracker.util.FileHandler;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

/**
 * Entry point for the console-based Expense Tracker application.
 * Provides a menu-driven CLI loop with robust input validation.
 */
public class Main {
    private static final String DATA_FILE = "transactions.csv";
    private static final DateTimeFormatter STRICT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter STRICT_MONTH_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM").withResolverStyle(ResolverStyle.STRICT);

    private final Scanner scanner;
    private final TransactionManager manager;

    public Main() {
        this.scanner = new Scanner(System.in);
        FileHandler fileHandler = new FileHandler(DATA_FILE);
        this.manager = new TransactionManager(fileHandler);

        int count = manager.loadTransactions();
        if (fileHandler.fileExists()) {
            System.out.println("Loaded " + count + " transaction(s) from " + DATA_FILE + ".");
        } else {
            System.out.println("No existing " + DATA_FILE + " found. Starting fresh (file will be created on save).");
        }
    }

    public static void main(String[] args) {
        Main app = new Main();
        app.run();
    }

    /**
     * Main menu loop. Always reads full lines via nextLine() to avoid
     * leftover newline bugs common with Scanner.nextInt().
     */
    private void run() {
        boolean running = true;

        while (running) {
            printMenu();
            Integer choice = readOptionalInt("Choose an option (1-10): ");
            if (choice == null) {
                System.out.println("\nInput stream closed. Exiting.");
                break;
            }

            switch (choice) {
                case 1:
                    handleAddTransaction(Income.TYPE);
                    break;
                case 2:
                    handleAddTransaction(Expense.TYPE);
                    break;
                case 3:
                    handleViewAll();
                    break;
                case 4:
                    handleViewSummary();
                    break;
                case 5:
                    handleFilterMenu();
                    break;
                case 6:
                    handleEditTransaction();
                    break;
                case 7:
                    handleDeleteTransaction();
                    break;
                case 8:
                    handleBudgetMenu();
                    break;
                case 9:
                    handleExportReport();
                    break;
                case 10:
                    System.out.println("Goodbye! All changes are saved in " + DATA_FILE + ".");
                    running = false;
                    break;
                default:
                    System.out.println("Invalid option. Please enter a number from 1 to 10.");
            }
        }

        scanner.close();
    }

    private void printMenu() {
        System.out.println();
        System.out.println("==========================================");
        System.out.println("          EXPENSE TRACKER MENU            ");
        System.out.println("==========================================");
        System.out.println("  1. Add Income");
        System.out.println("  2. Add Expense");
        System.out.println("  3. View All Transactions");
        System.out.println("  4. View Summary");
        System.out.println("  5. Filter Transactions");
        System.out.println("  6. Edit Transaction by ID");
        System.out.println("  7. Delete Transaction by ID");
        System.out.println("  8. Monthly Budget & Alerts");
        System.out.println("  9. Export Monthly Report (.txt)");
        System.out.println(" 10. Exit");
        System.out.println("==========================================");
    }

    private void handleAddTransaction(String type) {
        System.out.println("\n--- Add " + (Income.TYPE.equals(type) ? "Income" : "Expense") + " ---");

        double amount = readPositiveAmount("Amount: ");
        String category = readNonEmptyString("Category (e.g., Salary, Food, Rent): ");
        LocalDate date = readDate("Date (YYYY-MM-DD, press Enter for today): ", LocalDate.now());
        String note = readLine("Note (optional, press Enter to skip): ");

        try {
            Transaction saved;
            if (Income.TYPE.equals(type)) {
                saved = manager.addIncome(amount, category, date, note);
            } else {
                saved = manager.addExpense(amount, category, date, note);
            }
            System.out.println("Saved successfully: " + saved);
            if (Expense.TYPE.equals(type)) {
                printBudgetAlertIfTriggered(YearMonth.from(date));
            }
        } catch (IOException e) {
            System.err.println("Error: Could not save to " + DATA_FILE + " (" + e.getMessage() + ").");
        }
    }

    private void handleViewAll() {
        System.out.println("\n--- All Transactions ---");
        printTransactionsTable(manager.getAllTransactions());
    }

    private void handleViewSummary() {
        double totalIncome = manager.getTotalIncome();
        double totalExpenses = manager.getTotalExpenses();
        double netBalance = manager.getNetBalance();

        System.out.println();
        System.out.println("+----------------------+-----------------+");
        System.out.println("|         FINANCIAL SUMMARY              |");
        System.out.println("+----------------------+-----------------+");
        System.out.printf(Locale.US, "| Total Income         | %15.2f |%n", totalIncome);
        System.out.printf(Locale.US, "| Total Expenses       | %15.2f |%n", totalExpenses);
        System.out.println("+----------------------+-----------------+");
        System.out.printf(Locale.US, "| Net Balance          | %15.2f |%n", netBalance);
        System.out.println("+----------------------+-----------------+");

        YearMonth currentMonth = YearMonth.now();
        Double budget = manager.getMonthlyBudget(currentMonth);
        if (budget != null) {
            double spent = manager.getMonthlyExpenses(currentMonth);
            double percent = manager.getBudgetUsagePercent(currentMonth);
            System.out.printf(Locale.US, "%nBudget (%s): %.2f / %.2f (%.1f%% used - %s)%n",
                    currentMonth, spent, budget, percent, manager.getBudgetStatus(currentMonth));
            printBudgetAlertIfTriggered(currentMonth);
        }
    }

    private void handleFilterMenu() {
        System.out.println("\n--- Filter Transactions ---");
        System.out.println("  1. By Type (Income / Expense)");
        System.out.println("  2. By Category");
        System.out.println("  3. By Month (YYYY-MM)");
        System.out.println("  4. Back to Main Menu");

        int choice = readInt("Choose filter option (1-4): ");
        List<Transaction> results;

        switch (choice) {
            case 1:
                String type = readTransactionType("Enter type (INCOME or EXPENSE): ");
                results = manager.filterByType(type);
                System.out.println("\nFiltered by Type: " + type);
                printTransactionsTable(results);
                break;
            case 2:
                String category = readNonEmptyString("Enter category: ");
                results = manager.filterByCategory(category);
                System.out.println("\nFiltered by Category: " + category);
                printTransactionsTable(results);
                break;
            case 3:
                YearMonth month = readYearMonth("Enter month (YYYY-MM): ");
                results = manager.filterByMonth(month);
                System.out.println("\nFiltered by Month: " + month);
                printTransactionsTable(results);
                break;
            case 4:
                return;
            default:
                System.out.println("Invalid filter option.");
        }
    }

    private void handleEditTransaction() {
        System.out.println("\n--- Edit Transaction ---");
        if (manager.getAllTransactions().isEmpty()) {
            System.out.println("No transactions available to edit.");
            return;
        }

        printTransactionsTable(manager.getAllTransactions());
        int id = readInt("Enter ID of transaction to edit: ");
        Transaction existing = manager.findById(id);

        if (existing == null) {
            System.out.println("No transaction found with ID #" + id + ".");
            return;
        }

        System.out.println("Editing: " + existing);
        System.out.println("(Press Enter on any field to keep its current value.)");

        String newType = readOptionalType(
                "Type [" + existing.getType() + "] (INCOME/EXPENSE): ", existing.getType());
        double newAmount = readOptionalPositiveAmount(
                String.format(Locale.US, "Amount [%.2f]: ", existing.getAmount()), existing.getAmount());
        String newCategory = readOptionalNonEmpty(
                "Category [" + existing.getCategory() + "]: ", existing.getCategory());
        LocalDate newDate = readDate(
                "Date [" + existing.getDate() + "] (YYYY-MM-DD): ", existing.getDate());
        String noteInput = readLine(
                "Note [" + (existing.getNote().isEmpty() ? "-" : existing.getNote()) + "] (type '-' to clear): ");
        String newNote = noteInput.isEmpty() ? existing.getNote() : ("-".equals(noteInput) ? "" : noteInput);

        try {
            Transaction updated = manager.editTransaction(
                    id, newType, newAmount, newCategory, newDate, newNote);
            System.out.println("Updated successfully: " + updated);
            if (Expense.TYPE.equals(updated.getType())) {
                printBudgetAlertIfTriggered(YearMonth.from(updated.getDate()));
            }
        } catch (IOException e) {
            System.err.println("Error: Could not save changes to " + DATA_FILE + " (" + e.getMessage() + ").");
        }
    }

    private void handleDeleteTransaction() {
        System.out.println("\n--- Delete Transaction ---");
        if (manager.getAllTransactions().isEmpty()) {
            System.out.println("No transactions available to delete.");
            return;
        }

        printTransactionsTable(manager.getAllTransactions());
        int id = readInt("Enter ID of transaction to delete: ");
        Transaction existing = manager.findById(id);

        if (existing == null) {
            System.out.println("No transaction found with ID #" + id + ".");
            return;
        }

        System.out.println("Selected: " + existing);
        if (!readConfirmation("Are you sure you want to delete this transaction? (y/n): ")) {
            System.out.println("Delete cancelled.");
            return;
        }

        try {
            if (manager.deleteTransaction(id)) {
                System.out.println("Transaction #" + id + " deleted successfully.");
            }
        } catch (IOException e) {
            System.err.println("Error: Could not update " + DATA_FILE + " (" + e.getMessage() + ").");
        }
    }

    private void handleBudgetMenu() {
        System.out.println("\n--- Monthly Budget & Alerts ---");
        System.out.println("  1. Set / Update Monthly Budget");
        System.out.println("  2. View Budget Status for a Month");
        System.out.println("  3. Clear Monthly Budget");
        System.out.println("  4. Back to Main Menu");

        int choice = readInt("Choose option (1-4): ");
        if (choice == 4) {
            return;
        }

        YearMonth month = readYearMonth("Enter month (YYYY-MM, press Enter for current): ", YearMonth.now());

        switch (choice) {
            case 1:
                double limit = readPositiveAmount("Budget limit for " + month + ": ");
                try {
                    manager.setMonthlyBudget(month, limit);
                    System.out.printf(Locale.US, "Budget for %s set to %.2f.%n", month, limit);
                    printBudgetStatus(month);
                } catch (IOException e) {
                    System.err.println("Error: Could not save budget (" + e.getMessage() + ").");
                }
                break;
            case 2:
                printBudgetStatus(month);
                break;
            case 3:
                try {
                    if (manager.clearMonthlyBudget(month)) {
                        System.out.println("Cleared budget for " + month + ".");
                    } else {
                        System.out.println("No budget was set for " + month + ".");
                    }
                } catch (IOException e) {
                    System.err.println("Error: Could not update budgets file (" + e.getMessage() + ").");
                }
                break;
            default:
                System.out.println("Invalid option.");
        }
    }

    private void printBudgetStatus(YearMonth month) {
        Double limit = manager.getMonthlyBudget(month);
        double spent = manager.getMonthlyExpenses(month);
        if (limit == null) {
            System.out.printf(Locale.US, "No budget set for %s (expenses so far: %.2f).%n", month, spent);
            return;
        }
        double percent = manager.getBudgetUsagePercent(month);
        System.out.printf(Locale.US, "Budget for %s: %.2f | Spent: %.2f (%.1f%%) | Remaining: %.2f | Status: %s%n",
                month, limit, spent, percent, limit - spent, manager.getBudgetStatus(month));
        printBudgetAlertIfTriggered(month);
    }

    private void printBudgetAlertIfTriggered(YearMonth month) {
        String alert = manager.getBudgetAlert(month);
        if (alert != null) {
            System.out.println(">>> " + alert);
        }
    }

    private void handleExportReport() {
        System.out.println("\n--- Export Monthly Summary Report (.txt) ---");
        YearMonth month = readYearMonth("Enter month (YYYY-MM, press Enter for current): ", YearMonth.now());
        String defaultName = "report-" + month + ".txt";
        String inputName = readLine("Output filename (press Enter for " + defaultName + "): ");
        String fileName = inputName.isEmpty() ? defaultName : inputName;

        try {
            Path exported = manager.exportMonthlyReport(month, fileName);
            System.out.println("Report exported successfully to: " + exported);
        } catch (IOException e) {
            System.err.println("Error: Could not export report (" + e.getMessage() + ").");
        }
    }

    private void printTransactionsTable(List<Transaction> list) {
        if (list.isEmpty()) {
            System.out.println("No transactions found.");
            return;
        }

        String border = "+------+---------+------------+------------------+------------+--------------------------+";
        System.out.println(border);
        System.out.printf("| %-4s | %-7s | %10s | %-16s | %-10s | %-24s |%n",
                "ID", "TYPE", "AMOUNT", "CATEGORY", "DATE", "NOTE");
        System.out.println(border);

        for (Transaction t : list) {
            String noteDisplay = t.getNote().isEmpty() ? "-" : t.getNote();
            System.out.printf(Locale.US, "| %4d | %-7s | %10.2f | %-16s | %-10s | %-24s |%n",
                    t.getId(),
                    t.getType(),
                    t.getAmount(),
                    truncate(t.getCategory(), 16),
                    t.getDate().format(STRICT_DATE_FORMAT),
                    truncate(noteDisplay, 24));
        }

        System.out.println(border);
        System.out.println("Showing " + list.size() + " transaction(s).");
    }

    private String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength - 3) + "...";
    }

    // -------------------------------------------------------------------------
    // Input Validation Helpers
    // -------------------------------------------------------------------------

    private String readLine(String prompt) {
        System.out.print(prompt);
        if (!scanner.hasNextLine()) {
            return "";
        }
        return scanner.nextLine().trim();
    }

    private Integer readOptionalInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            if (!scanner.hasNextLine()) {
                return null;
            }
            String input = scanner.nextLine().trim();
            try {
                return Integer.parseInt(input);
            } catch (NumberFormatException e) {
                System.out.println("Invalid input. Please enter a whole number.");
            }
        }
    }

    private int readInt(String prompt) {
        while (true) {
            String input = readLine(prompt);
            try {
                return Integer.parseInt(input);
            } catch (NumberFormatException e) {
                System.out.println("Invalid input. Please enter a valid integer ID.");
            }
        }
    }

    private double readPositiveAmount(String prompt) {
        while (true) {
            String input = readLine(prompt);
            try {
                double amount = Double.parseDouble(input);
                if (Double.isFinite(amount) && amount > 0) {
                    return amount;
                }
                System.out.println("Amount must be greater than zero.");
            } catch (NumberFormatException e) {
                System.out.println("Invalid amount. Please enter a numeric value (e.g., 250.50).");
            }
        }
    }

    private double readOptionalPositiveAmount(String prompt, double defaultValue) {
        while (true) {
            String input = readLine(prompt);
            if (input.isEmpty()) {
                return defaultValue;
            }
            try {
                double amount = Double.parseDouble(input);
                if (Double.isFinite(amount) && amount > 0) {
                    return amount;
                }
                System.out.println("Amount must be greater than zero.");
            } catch (NumberFormatException e) {
                System.out.println("Invalid amount. Please enter a numeric value or press Enter to keep current.");
            }
        }
    }

    private String readNonEmptyString(String prompt) {
        while (true) {
            String input = readLine(prompt);
            if (!input.isEmpty()) {
                return input;
            }
            System.out.println("This field cannot be empty. Please try again.");
        }
    }

    private String readOptionalNonEmpty(String prompt, String defaultValue) {
        String input = readLine(prompt);
        return input.isEmpty() ? defaultValue : input;
    }

    private String readTransactionType(String prompt) {
        while (true) {
            String input = readLine(prompt).toUpperCase(Locale.ROOT);
            if (Income.TYPE.equals(input) || Expense.TYPE.equals(input)) {
                return input;
            }
            System.out.println("Invalid type. Please enter INCOME or EXPENSE.");
        }
    }

    private String readOptionalType(String prompt, String defaultValue) {
        while (true) {
            String input = readLine(prompt).toUpperCase(Locale.ROOT);
            if (input.isEmpty()) {
                return defaultValue;
            }
            if (Income.TYPE.equals(input) || Expense.TYPE.equals(input)) {
                return input;
            }
            System.out.println("Invalid type. Enter INCOME, EXPENSE, or press Enter to keep " + defaultValue + ".");
        }
    }

    private LocalDate readDate(String prompt, LocalDate defaultDate) {
        while (true) {
            String input = readLine(prompt);
            if (input.isEmpty()) {
                return defaultDate;
            }
            try {
                return LocalDate.parse(input, STRICT_DATE_FORMAT);
            } catch (DateTimeParseException e) {
                System.out.println("Invalid date. Please use YYYY-MM-DD (e.g., 2026-12-19).");
            }
        }
    }

    private YearMonth readYearMonth(String prompt) {
        return readYearMonth(prompt, null);
    }

    private YearMonth readYearMonth(String prompt, YearMonth defaultMonth) {
        while (true) {
            String input = readLine(prompt);
            if (input.isEmpty() && defaultMonth != null) {
                return defaultMonth;
            }
            try {
                return YearMonth.parse(input, STRICT_MONTH_FORMAT);
            } catch (DateTimeParseException e) {
                System.out.println("Invalid month. Please use YYYY-MM (e.g., 2026-12).");
            }
        }
    }

    private boolean readConfirmation(String prompt) {
        while (true) {
            String input = readLine(prompt).toLowerCase(Locale.ROOT);
            if ("y".equals(input) || "yes".equals(input)) {
                return true;
            }
            if ("n".equals(input) || "no".equals(input)) {
                return false;
            }
            System.out.println("Please enter 'y' or 'n'.");
        }
    }
}
