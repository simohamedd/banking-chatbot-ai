package com.simo.chatbot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Writes amounts the way customers read them: £1,250.00. */
public final class Money {

    private Money() {
    }

    /** The amount in pounds with thousands separators and two decimal places, for example "£1,250.00" or "-£5.80". */
    public static String format(BigDecimal amount) {
        BigDecimal pence = amount.setScale(2, RoundingMode.HALF_UP);
        String digits = String.format(Locale.UK, "%,.2f", pence.abs());
        return (pence.signum() < 0 ? "-£" : "£") + digits;
    }
}
