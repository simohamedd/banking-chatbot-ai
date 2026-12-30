package com.simo.chatbot;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** A tiny in-memory bank for the chatbot to talk to. */
public class Bank {

    public record Payment(LocalDate date, String description, BigDecimal amount) { }

    /** Money that went out (and how many payments that was) and money that came in over a period. */
    public record Spending(BigDecimal out, int payments, BigDecimal in) { }

    private final String ownAccount;
    private BigDecimal balance;
    private boolean cardBlocked;
    private final List<Payment> payments = new ArrayList<>();
    private final Map<String, String> payees = new LinkedHashMap<>();

    public Bank(String ownAccount, BigDecimal openingBalance) {
        this.ownAccount = ownAccount;
        this.balance = openingBalance;
    }

    public static Bank demo() {
        Bank b = new Bank("10203040", new BigDecimal("1250.00"));
        LocalDate today = LocalDate.now();
        b.payments.add(new Payment(today.minusDays(1), "Tesco", new BigDecimal("-32.18")));
        b.payments.add(new Payment(today.minusDays(2), "Salary", new BigDecimal("2100.00")));
        b.payments.add(new Payment(today.minusDays(3), "TfGM travel", new BigDecimal("-5.80")));
        b.payments.add(new Payment(today.minusDays(4), "Netflix", new BigDecimal("-10.99")));
        b.payees.put("12345678", "Savings pot");
        b.payees.put("87654321", "Yusuf (flatmate)");
        return b;
    }

    public BigDecimal balance() { return balance; }
    public boolean cardBlocked() { return cardBlocked; }
    public String ownAccount() { return ownAccount; }
    public String payeeName(String account) { return payees.getOrDefault(account, "account " + account); }

    /** True when the account number belongs to one of the saved payees. */
    public boolean isSavedPayee(String account) { return payees.containsKey(account); }

    /** Saved payees as account number to name, in the order they were added. */
    public Map<String, String> payees() { return Collections.unmodifiableMap(payees); }

    /** Finds a saved payee whose name appears in the message, for example "Yusuf" in "send £20 to yusuf". */
    public Optional<String> payeeMentionedIn(String text) {
        String lower = " " + text.toLowerCase(Locale.UK).replaceAll("[^a-z0-9]+", " ") + " ";
        for (var e : payees.entrySet()) {
            for (String word : e.getValue().toLowerCase(Locale.UK).split("[^a-z0-9]+")) {
                if (word.length() >= 3 && lower.contains(" " + word + " ")) return Optional.of(e.getKey());
            }
        }
        return Optional.empty();
    }

    /**
     * The n most recent payments, newest first. Payments only carry a date, so on the same day the one
     * added last comes first.
     */
    public List<Payment> recent(int n) {
        List<Payment> newestAddedFirst = new ArrayList<>(payments);
        Collections.reverse(newestAddedFirst);
        // The sort is stable, so payments on the same day keep the newest-added-first order.
        return newestAddedFirst.stream()
                .sorted(Comparator.comparing(Payment::date).reversed())
                .limit(n)
                .toList();
    }

    /** Adds up the payments made on or after {@code from}, keeping money out and money in apart. */
    public Spending spendingSince(LocalDate from) {
        BigDecimal out = BigDecimal.ZERO, in = BigDecimal.ZERO;
        int count = 0;
        for (Payment p : payments) {
            if (p.date().isBefore(from)) continue;
            if (p.amount().signum() < 0) { out = out.add(p.amount().negate()); count++; }
            else in = in.add(p.amount());
        }
        return new Spending(out, count, in);
    }

    /** Why a transfer to this account can't be made, or empty if it's fine. */
    public Optional<String> recipientProblem(String to) {
        return to.equals(ownAccount) ? Optional.of("That's your own account") : Optional.empty();
    }

    /** Why this amount can't be sent, or empty if it's fine. */
    public Optional<String> amountProblem(BigDecimal amount) {
        if (amount.signum() <= 0) return Optional.of("The amount needs to be more than £0");
        if (amount.stripTrailingZeros().scale() > 2)
            return Optional.of("I can only send whole pennies, so use at most two decimal places");
        if (amount.compareTo(balance) > 0) return Optional.of("You only have " + Money.format(balance) + " available");
        return Optional.empty();
    }

    public void transfer(String to, BigDecimal amount) {
        Optional<String> problem = recipientProblem(to).or(() -> amountProblem(amount));
        if (problem.isPresent()) throw new IllegalArgumentException(problem.get());
        balance = balance.subtract(amount);
        payments.add(new Payment(LocalDate.now(), "Transfer to " + payeeName(to), amount.negate()));
    }

    public void blockCard() {
        cardBlocked = true;
    }

    public void unblockCard() {
        cardBlocked = false;
    }
}
