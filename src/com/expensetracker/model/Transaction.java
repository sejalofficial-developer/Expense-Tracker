package com.expensetracker.model;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;

/**
 * Abstract base class representing a financial transaction.
 *
 * OOP concepts demonstrated:
 * - Abstraction: Cannot be instantiated directly; defines abstract methods
 *   getType() and getSignedAmount() that subclasses must implement.
 * - Encapsulation: All fields are private with validated getters and setters.
 */
public abstract class Transaction {
    private final int id;
    private double amount;
    private String category;
    private LocalDate date;
    private String note;

    /**
     * Constructs a Transaction with validated fields.
     *
     * @param id       unique positive identifier
     * @param amount   transaction amount (must be positive and finite)
     * @param category non-empty category name (e.g., Salary, Food)
     * @param date     date of the transaction (cannot be null)
     * @param note     optional description (null is normalized to empty string)
     */
    protected Transaction(int id, double amount, String category, LocalDate date, String note) {
        if (id <= 0) {
            throw new IllegalArgumentException("Transaction ID must be positive.");
        }
        this.id = id;
        setAmount(amount);
        setCategory(category);
        setDate(date);
        setNote(note);
    }

    /**
     * Returns the transaction type label ("INCOME" or "EXPENSE").
     * Implemented polymorphically by subclasses.
     */
    public abstract String getType();

    /**
     * Returns the signed amount for balance calculations:
     * positive for income, negative for expense.
     */
    public abstract double getSignedAmount();

    public int getId() {
        return id;
    }

    public double getAmount() {
        return amount;
    }

    public void setAmount(double amount) {
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("Amount must be a positive number.");
        }
        this.amount = amount;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        if (category == null || category.trim().isEmpty()) {
            throw new IllegalArgumentException("Category cannot be empty.");
        }
        this.category = category.trim();
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = Objects.requireNonNull(date, "Date cannot be null.");
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = (note == null) ? "" : note.trim();
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "[#%d] %s | %.2f | %s | %s | %s",
                id, getType(), amount, category, date, note.isEmpty() ? "-" : note);
    }
}
