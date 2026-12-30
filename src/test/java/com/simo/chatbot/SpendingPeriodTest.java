package com.simo.chatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SpendingPeriodTest {

    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 12, 30);

    private static Optional<Entities.Period> period(LocalDate from, String label) {
        return Optional.of(new Entities.Period(from, label));
    }

    @Test
    void readsTheSpendingPeriodAskedFor() {
        assertEquals(period(WEDNESDAY, "today"), Entities.spendingPeriod("spent today", WEDNESDAY));
        assertEquals(period(LocalDate.of(2026, 12, 28), "this week"), Entities.spendingPeriod("how much this week?", WEDNESDAY));
        assertEquals(period(LocalDate.of(2026, 12, 1), "this month"), Entities.spendingPeriod("This Month", WEDNESDAY));
        assertEquals(period(LocalDate.of(2026, 12, 17), "in the last 14 days"),
                Entities.spendingPeriod("in the past 14 days", WEDNESDAY));
    }

    @Test
    void lastWeekAndLastMonthAreCountedInDays() {
        assertEquals(period(LocalDate.of(2026, 12, 24), "in the last 7 days"), Entities.spendingPeriod("last week", WEDNESDAY));
        assertEquals(period(LocalDate.of(2026, 12, 1), "in the last 30 days"),
                Entities.spendingPeriod("previous month", WEDNESDAY));
        assertEquals(period(WEDNESDAY, "today"), Entities.spendingPeriod("last 1 day", WEDNESDAY));
    }

    @Test
    void noPeriodWhenNoneIsGiven() {
        assertEquals(Optional.empty(), Entities.spendingPeriod("last 0 days", WEDNESDAY));
        assertEquals(Optional.empty(), Entities.spendingPeriod("how much have i spent", WEDNESDAY));
    }

    @Test
    void periodIsNotReadAsAnAmount() {
        assertEquals(Optional.empty(), Entities.amount(Entities.withoutPeriod("spent in the last 7 days")));
    }
}
