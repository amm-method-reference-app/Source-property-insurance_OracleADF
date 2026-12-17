package com.example.pins.rules;

/** Money helpers. All amounts are long minor units (cents); no floating point is used for stored values. */
public final class Money {
    private Money() { }

    public static long parse(String text) {
        if (text == null) { throw new ValidationException("Amount is required"); }
        String t = text.trim();
        if (!t.matches("\\d{1,13}(\\.\\d{1,2})?")) { throw new ValidationException("Invalid amount: " + t); }
        int dot = t.indexOf('.');
        if (dot < 0) { return Long.parseLong(t) * 100L; }
        String frac = (t.substring(dot + 1) + "0").substring(0, 2);
        return Long.parseLong(t.substring(0, dot)) * 100L + Long.parseLong(frac);
    }

    public static String format(long cents) {
        long abs = Math.abs(cents);
        return (cents < 0 ? "-" : "") + (abs / 100) + "." + (abs % 100 < 10 ? "0" : "") + (abs % 100);
    }

    public static long requirePositive(long cents) {
        if (cents <= 0) { throw new ValidationException("Amount must be greater than zero"); }
        return cents;
    }

    /** Multiply cents by a rate expressed in basis points (1/100 of a percent), rounding half up. */
    public static long applyBasisPoints(long cents, long basisPoints) {
        return (cents * basisPoints + 5000L) / 10000L;
    }
}
