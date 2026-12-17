package com.example.pins.rules;

import java.util.Date;
import java.util.Map;

/** Pure rules for reinsurance, installments, commissions, refunds, templates and moratoria. */
public final class FinanceRules {
    private FinanceRules() { }

    /** Share of the sum insured above the retention that is ceded, in basis points of the excess. Returns {cededSi, cededPremium}. */
    public static long[] cede(long sumInsured, long premium, long retention, long cessionBp) {
        Money.requirePositive(sumInsured);
        if (cessionBp < 1 || cessionBp > 10000) { throw new ValidationException("Cession share must be 1-10000 basis points"); }
        if (sumInsured <= retention) { return new long[] {0L, 0L}; }
        long excess = sumInsured - retention;
        long cededSi = Money.applyBasisPoints(excess, cessionBp);
        long cededPremium = sumInsured == 0 ? 0 : premium * cededSi / sumInsured;
        return new long[] {cededSi, cededPremium};
    }

    /** Splits total into n parts that sum exactly to total; the remainder goes to the first installments. */
    public static long[] splitInstallments(long total, int n) {
        Money.requirePositive(total);
        if (n < 2 || n > 12) { throw new ValidationException("Installments must be between 2 and 12"); }
        if (total < n) { throw new ValidationException("Amount too small to split"); }
        long[] parts = new long[n];
        long base = total / n, rem = total % n;
        for (int i = 0; i < n; i++) { parts[i] = base + (i < rem ? 1 : 0); }
        return parts;
    }

    public static long commission(long premium, long basisPoints) {
        if (premium < 0) { throw new ValidationException("Premium cannot be negative"); }
        return Money.applyBasisPoints(premium, basisPoints);
    }

    /** A refund may not exceed what was paid net of earlier non-rejected refunds, nor the configured cap. */
    public static void checkRefund(long amount, long paid, long alreadyRefunded, long cap) {
        Money.requirePositive(amount);
        if (amount > paid - alreadyRefunded) { throw new ValidationException("Refund exceeds paid amount less earlier refunds"); }
        if (amount > cap) { throw new ValidationException("Refund exceeds the configured maximum"); }
    }

    public static void checkRecoveryReceipt(long expected, long received, long incoming) {
        Money.requirePositive(incoming);
        if (received + incoming > expected) { throw new ValidationException("Recovery received would exceed expected amount"); }
    }

    /** Replaces {{key}} placeholders. Unknown placeholders are an error so nothing silently renders blank. */
    public static String render(String template, Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < template.length()) {
            int s = template.indexOf("{{", i);
            if (s < 0) { out.append(template.substring(i)); break; }
            int e = template.indexOf("}}", s);
            if (e < 0) { throw new ValidationException("Unterminated placeholder"); }
            out.append(template.substring(i, s));
            String key = template.substring(s + 2, e).trim();
            if (!values.containsKey(key)) { throw new ValidationException("Unknown placeholder " + key); }
            out.append(values.get(key));
            i = e + 2;
        }
        return out.toString();
    }

    public static boolean inMoratorium(Date day, Date start, Date end) {
        return !day.before(start) && !day.after(end);
    }
}
