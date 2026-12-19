package com.expensetracker.model;

import java.time.LocalDate;

/**
 * Represents an expense transaction (e.g., Food, Rent, Transport).
 *
 * OOP concepts demonstrated:
 * - Inheritance: Extends Transaction and reuses its fields/validation via super().
 * - Polymorphism: Overrides getType() and getSignedAmount().
 */
public class Expense extends Transaction {
    public static final String TYPE = "EXPENSE";

    public Expense(int id, double amount, String category, LocalDate date, String note) {
        super(id, amount, category, date, note);
    }

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public double getSignedAmount() {
        return -getAmount();
    }
}
