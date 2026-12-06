package com.simo.chatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void groupsThousandsAndShowsPence() {
        assertEquals("£0.00", Money.format(BigDecimal.ZERO));
        assertEquals("£5.80", Money.format(new BigDecimal("5.8")));
        assertEquals("£999.99", Money.format(new BigDecimal("999.99")));
        assertEquals("£1,000.00", Money.format(new BigDecimal("1000")));
        assertEquals("£1,250.50", Money.format(new BigDecimal("1250.50")));
        assertEquals("£12,345,678.00", Money.format(new BigDecimal("12345678")));
    }

    @Test
    void putsTheMinusSignBeforeThePoundSign() {
        assertEquals("-£32.18", Money.format(new BigDecimal("-32.18")));
        assertEquals("-£2,100.00", Money.format(new BigDecimal("-2100")));
    }

    @Test
    void roundsToWholePence() {
        assertEquals("£10.01", Money.format(new BigDecimal("10.005")));
        assertEquals("£10.00", Money.format(new BigDecimal("10.004")));
    }
}
