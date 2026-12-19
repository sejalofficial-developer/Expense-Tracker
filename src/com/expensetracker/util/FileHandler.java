package com.expensetracker.util;

import com.expensetracker.model.Expense;
import com.expensetracker.model.Income;
import com.expensetracker.model.Transaction;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Handles reading and writing Transaction records to a local CSV file,
 * monthly budgets to a CSV file, and monthly summary reports to .txt files
 * using BufferedReader and BufferedWriter with try-with-resources.
 *
 * CSV format: id,type,amount,category,date,note
 */
public class FileHandler {
    private static final String HEADER = "id,type,amount,category,date,note";
    private static final String BUDGET_HEADER = "month,limit";
    private static final DateTimeFormatter STRICT_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter STRICT_MONTH_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM").withResolverStyle(ResolverStyle.STRICT);

    private final Path filePath;
    private final Path budgetFilePath;

    public FileHandler(String fileName) {
        this(fileName, "budgets.csv");
    }

    public FileHandler(String fileName, String budgetFileName) {
        this.filePath = Paths.get(fileName);
        this.budgetFilePath = Paths.get(budgetFileName);
    }

    public Path getFilePath() {
        return filePath;
    }

    public boolean fileExists() {
        return Files.exists(filePath);
    }

    /**
     * Loads all valid transactions from the CSV file.
     * Returns an empty list if the file does not exist yet.
     * Malformed lines are skipped with a warning so the app does not crash.
     */
    public List<Transaction> loadTransactions() {
        List<Transaction> loaded = new ArrayList<>();

        if (!Files.exists(filePath)) {
            return loaded;
        }

        // try-with-resources automatically closes BufferedReader even if an error occurs
        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                // Strip UTF-8 BOM if the CSV was saved by Excel, Notepad, or PowerShell
                if (lineNumber == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                String trimmed = line.trim();

                // Skip empty lines and the CSV header row
                if (trimmed.isEmpty() || (lineNumber == 1 && trimmed.equalsIgnoreCase(HEADER))) {
                    continue;
                }

                Transaction transaction = parseTransaction(line, lineNumber);
                if (transaction != null) {
                    loaded.add(transaction);
                }
            }
        } catch (IOException e) {
            System.err.println("Warning: Could not read file '" + filePath + "': " + e.getMessage());
        }

        return loaded;
    }

    /**
     * Saves all transactions to the CSV file, overwriting the previous contents.
     */
    public void saveTransactions(List<Transaction> transactions) throws IOException {
        Path parent = filePath.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        // try-with-resources guarantees the writer is flushed and closed properly
        try (BufferedWriter writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
            writer.write(HEADER);
            writer.newLine();

            for (Transaction t : transactions) {
                writer.write(toCsvRow(t));
                writer.newLine();
            }
        }
    }

    /**
     * Loads per-month budget limits from budgets.csv.
     * Returns an empty map if the file does not exist yet.
     */
    public Map<YearMonth, Double> loadBudgets() {
        Map<YearMonth, Double> budgets = new LinkedHashMap<>();
        if (!Files.exists(budgetFilePath)) {
            return budgets;
        }

        try (BufferedReader reader = Files.newBufferedReader(budgetFilePath, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty() || (lineNumber == 1 && trimmed.equalsIgnoreCase(BUDGET_HEADER))) {
                    continue;
                }

                String[] parts = trimmed.split(",", -1);
                if (parts.length != 2) {
                    System.err.println("Warning: Skipping malformed budget line " + lineNumber + ".");
                    continue;
                }

                try {
                    YearMonth month = YearMonth.parse(parts[0].trim(), STRICT_MONTH_FORMATTER);
                    double limit = Double.parseDouble(parts[1].trim());
                    if (Double.isFinite(limit) && limit > 0) {
                        budgets.put(month, limit);
                    } else {
                        System.err.println("Warning: Skipping budget line " + lineNumber + " (limit must be positive).");
                    }
                } catch (DateTimeParseException | NumberFormatException e) {
                    System.err.println("Warning: Skipping malformed budget line " + lineNumber + ".");
                }
            }
        } catch (IOException e) {
            System.err.println("Warning: Could not read budgets file '" + budgetFilePath + "': " + e.getMessage());
        }

        return budgets;
    }

    /**
     * Saves all per-month budget limits to budgets.csv.
     */
    public void saveBudgets(Map<YearMonth, Double> budgets) throws IOException {
        Path parent = budgetFilePath.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter writer = Files.newBufferedWriter(budgetFilePath, StandardCharsets.UTF_8)) {
            writer.write(BUDGET_HEADER);
            writer.newLine();

            for (Map.Entry<YearMonth, Double> entry : budgets.entrySet()) {
                writer.write(entry.getKey().format(STRICT_MONTH_FORMATTER)
                        + "," + String.format(Locale.US, "%.2f", entry.getValue()));
                writer.newLine();
            }
        }
    }

    /**
     * Exports a formatted plain-text monthly summary report to the given file path.
     *
     * @return absolute Path to the created report file
     */
    public Path writeTextReport(String fileName, String content) throws IOException {
        Path reportPath = Paths.get(fileName).toAbsolutePath().normalize();
        Path parent = reportPath.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter writer = Files.newBufferedWriter(reportPath, StandardCharsets.UTF_8)) {
            writer.write(content);
        }

        return reportPath;
    }

    /**
     * Converts a Transaction object into a properly escaped CSV row.
     */
    private String toCsvRow(Transaction t) {
        return t.getId()
                + "," + t.getType()
                + "," + String.format(Locale.US, "%.2f", t.getAmount())
                + "," + escapeCsv(t.getCategory())
                + "," + t.getDate().format(STRICT_DATE_FORMATTER)
                + "," + escapeCsv(t.getNote());
    }

    /**
     * Parses a single CSV line into an Income or Expense instance.
     * Returns null if the row is malformed.
     */
    private Transaction parseTransaction(String line, int lineNumber) {
        List<String> fields = parseCsvLine(line);
        if (fields.size() != 6) {
            System.err.println("Warning: Skipping malformed line " + lineNumber
                    + " (expected 6 columns, found " + fields.size() + ").");
            return null;
        }

        try {
            int id = Integer.parseInt(fields.get(0).trim());
            String type = fields.get(1).trim().toUpperCase(Locale.ROOT);
            double amount = Double.parseDouble(fields.get(2).trim());
            String category = fields.get(3).trim();
            LocalDate date = LocalDate.parse(fields.get(4).trim(), STRICT_DATE_FORMATTER);
            String note = fields.get(5);

            if (Income.TYPE.equals(type)) {
                return new Income(id, amount, category, date, note);
            } else if (Expense.TYPE.equals(type)) {
                return new Expense(id, amount, category, date, note);
            } else {
                System.err.println("Warning: Skipping line " + lineNumber
                        + " (unknown transaction type: '" + type + "').");
                return null;
            }
        } catch (DateTimeParseException e) {
            System.err.println("Warning: Skipping line " + lineNumber
                    + " (invalid date format: '" + fields.get(4) + "').");
        } catch (IllegalArgumentException e) {
            System.err.println("Warning: Skipping line " + lineNumber
                    + " (" + e.getMessage() + ").");
        }

        return null;
    }

    /**
     * Escapes a CSV field if it contains commas or double quotes.
     * Newlines are normalized to spaces so each record stays on a single line.
     */
    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        String sanitized = value.replace("\r", " ").replace("\n", " ");
        boolean needsQuotes = sanitized.contains(",")
                || sanitized.contains("\"")
                || sanitized.startsWith(" ")
                || sanitized.endsWith(" ");

        if (needsQuotes) {
            return "\"" + sanitized.replace("\"", "\"\"") + "\"";
        }
        return sanitized;
    }

    /**
     * Parses a CSV line respecting quoted fields and escaped double quotes ("").
     */
    private List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);

            if (inQuotes) {
                if (ch == '"') {
                    // Check for an escaped double quote ("")
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    fields.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }

        fields.add(current.toString());
        return fields;
    }
}
