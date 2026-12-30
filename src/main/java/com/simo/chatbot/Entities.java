package com.simo.chatbot;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pulls amounts and account numbers out of a message. */
public final class Entities {

    private static final Pattern ACCOUNT = Pattern.compile("\\b(\\d{8})\\b");
    /**
     * An account number written in two groups of four, as in "8765 4321" or "8765-4321". Not when it is written as
     * money ("£1000 2000") or is part of a longer number.
     */
    private static final Pattern SPLIT_ACCOUNT = Pattern.compile(
            "(?<![£\\d.,])(?<!£\\s)(?<!\\d[ -])\\b(\\d{4})(?: |-)(\\d{4})\\b(?![.,]\\d)(?![ -]\\d)"
            + "(?!\\s?(?:pounds?|quid|gbp|p|pence|k)\\b)",
            Pattern.CASE_INSENSITIVE);
    /**
     * A run of 7 or 9 to 12 digits that isn't written as money: most likely an account number with a digit
     * missing or one too many. Six digits or fewer are read as an amount instead.
     */
    private static final Pattern NEAR_ACCOUNT = Pattern.compile(
            "(?<![£\\d.,])\\b(\\d{7}|\\d{9,12})\\b(?![.,]\\d)(?!\\s?(?:pounds?|quid|gbp|p|pence|k)\\b)",
            Pattern.CASE_INSENSITIVE);
    /** Digits grouped in thousands with commas ("1,000", "12,500"), not followed by another digit. */
    private static final String GROUPED = "\\d{1,3}(?:,\\d{3})+(?!\\d)";
    /**
     * Any number of decimals is read, so "£20.555" isn't taken as £20.55 (or "20.555" as £20); the bank then
     * refuses the fraction of a penny instead of quietly sending a different amount.
     */
    private static final String PENCE = "(?:\\.\\d+)?";
    /** Shorthand for thousands, as in "£2k" or "1.5k". */
    private static final String THOUSANDS = "(k\\b)?";
    private static final Pattern AMOUNT = Pattern.compile(
            "£\\s?((?:" + GROUPED + "|\\d+)" + PENCE + ")" + THOUSANDS
            + "|\\b((?:" + GROUPED + "|\\d+)" + PENCE + ")" + THOUSANDS + "\\s?(?:pounds?|quid|gbp)\\b"
            + "|\\b(\\d{1,3})\\s?(?:p|pence)\\b"
            + "|\\b((?:" + GROUPED + "|\\d{1,6})" + PENCE + ")" + THOUSANDS + "\\b",
            Pattern.CASE_INSENSITIVE);

    /** "last 3 transactions", "my 10 most recent payments", "past 4 purchases". */
    private static final Pattern COUNT = Pattern.compile(
            "\\b(?:last|latest|recent|past|previous)\\s+(\\d{1,3})\\b"
            + "|\\b(\\d{1,3})\\s+(?:(?:most\\s+)?recent\\s+|latest\\s+|last\\s+)?(?:transactions?|payments?|purchases?)\\b",
            Pattern.CASE_INSENSITIVE);

    /** "today", "this week", "this month", "last 14 days", "past week", "previous month". */
    private static final Pattern PERIOD = Pattern.compile(
            "\\b(?:(today)|this\\s+(week|month)|(?:last|past|previous)\\s+(?:(\\d{1,3})\\s+days?|(week|month)))\\b",
            Pattern.CASE_INSENSITIVE);

    /** The days a spending question covers, from {@code from} up to and including today, and how to say it. */
    public record Period(LocalDate from, String label) { }

    private Entities() {
    }

    public static Optional<String> account(String text) {
        Matcher m = ACCOUNT.matcher(joinSplitAccounts(text));
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * A number in the message that looks like a mistyped account number (7 or 9 to 12 digits), so the bot can
     * say what's wrong with it instead of ignoring it.
     */
    public static Optional<String> wrongLengthAccount(String text) {
        Matcher m = NEAR_ACCOUNT.matcher(joinSplitAccounts(text));
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * The first amount in the message that isn't an 8-digit account number. Thousands separators are
     * understood ("£1,250.50" is 1250.50), as is "k" for thousands ("£1.5k" is 1500), and pence are read as
     * pounds ("50p" is 0.50); a comma followed by a space ("20, 30") still separates two numbers. An amount
     * that goes below a penny ("£20.555") is returned exactly as given, not rounded.
     */
    public static Optional<BigDecimal> amount(String text) {
        // "8765 4321" is one account number, not an amount of £8,765 followed by another number.
        Matcher m = AMOUNT.matcher(joinSplitAccounts(text));
        while (m.find()) {
            if (m.group(5) != null) return Optional.of(new BigDecimal(m.group(5)).movePointLeft(2));
            int g = m.group(1) != null ? 1 : m.group(3) != null ? 3 : 6;
            String v = m.group(g);
            boolean thousands = m.group(g + 1) != null;
            if (!thousands && v.length() == 8 && !v.contains(".") && !v.contains(",")) continue;
            BigDecimal pounds = new BigDecimal(v.replace(",", ""));
            if (thousands) pounds = pounds.movePointRight(3);
            // Keep a fraction of a penny as it was typed, so it can be refused rather than rounded away.
            if (pounds.stripTrailingZeros().scale() > 2) return Optional.of(pounds);
            return Optional.of(pounds.setScale(2, java.math.RoundingMode.UNNECESSARY));
        }
        return Optional.empty();
    }

    /** The message with any account number written in two groups ("8765 4321") joined back into eight digits. */
    static String joinSplitAccounts(String text) {
        return SPLIT_ACCOUNT.matcher(text).replaceAll("$1$2");
    }

    /** How many transactions the customer asked to see, if they gave a number above zero. */
    public static Optional<Integer> transactionCount(String text) {
        Matcher m = COUNT.matcher(text);
        if (!m.find()) return Optional.empty();
        int n = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
        return n > 0 ? Optional.of(n) : Optional.empty();
    }

    /**
     * The message with any "last 3 transactions" style count taken out, so the count isn't mistaken for an
     * amount of money.
     */
    public static String withoutTransactionCount(String text) {
        return COUNT.matcher(text).replaceAll(" ");
    }

    /**
     * The period a spending question asks about, if it names one. "This week" starts on Monday and "this month" on
     * the 1st; "last week" and "last month" are read as the last 7 and 30 days, and the label says so.
     */
    public static Optional<Period> spendingPeriod(String text, LocalDate today) {
        Matcher m = PERIOD.matcher(text);
        if (!m.find()) return Optional.empty();
        if (m.group(1) != null) return Optional.of(new Period(today, "today"));
        if (m.group(2) != null) return Optional.of(m.group(2).equalsIgnoreCase("week")
                ? new Period(today.with(DayOfWeek.MONDAY), "this week")
                : new Period(today.withDayOfMonth(1), "this month"));
        int days = m.group(3) != null ? Integer.parseInt(m.group(3)) : m.group(4).equalsIgnoreCase("week") ? 7 : 30;
        if (days == 0) return Optional.empty();
        return Optional.of(days == 1 ? new Period(today, "today")
                : new Period(today.minusDays(days - 1), "in the last " + days + " days"));
    }

    /** The message with any spending period taken out, so "last 7 days" isn't mistaken for an amount of money. */
    public static String withoutPeriod(String text) {
        return PERIOD.matcher(text).replaceAll(" ");
    }
}
