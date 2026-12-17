package com.example.pins.rules;

import java.util.Date;

public final class Validators {
    private Validators() { }

    public static String requireText(String v, String field, int max) {
        if (v == null || v.trim().length() == 0) { throw new ValidationException(field + " is required"); }
        String t = v.trim();
        if (t.length() > max) { throw new ValidationException(field + " is longer than " + max + " characters"); }
        return t;
    }

    public static String optionalEmail(String v) {
        if (v == null || v.trim().length() == 0) { return null; }
        String t = v.trim();
        if (!t.matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}") || t.length() > 80) { throw new ValidationException("Invalid email address"); }
        return t;
    }

    public static void requireDateOrder(Date effective, Date expiry) {
        if (effective == null || expiry == null) { throw new ValidationException("Effective and expiry dates are required"); }
        if (!expiry.after(effective)) { throw new ValidationException("Expiry must be after effective date"); }
    }

    public static void requireLossWithinTerm(Date loss, Date effective, Date expiry) {
        if (loss == null) { throw new ValidationException("Loss date is required"); }
        if (loss.before(effective) || loss.after(expiry)) { throw new ValidationException("Loss date is outside the policy term"); }
        if (loss.after(new Date())) { throw new ValidationException("Loss date cannot be in the future"); }
    }

    /** Payment limit: payment must be positive, within the reserve, and above-limit amounts need APPROVER (ADMIN) role. */
    public static void checkClaimPayment(long amount, long reserve, long approvalLimit, boolean canApprove) {
        Money.requirePositive(amount);
        if (amount > reserve) { throw new ValidationException("Payment exceeds outstanding reserve"); }
        if (amount > approvalLimit && !canApprove) { throw new AccessDeniedException("Payment above approval limit needs an administrator"); }
    }

    /** RFC 4180 style CSV escaping; also neutralises spreadsheet formula injection. */
    public static String csv(String v) {
        if (v == null) { return ""; }
        String s = v;
        if (s.length() > 0 && "=+-@".indexOf(s.charAt(0)) >= 0) { s = "'" + s; }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public static String safeFileName(String name) {
        String n = requireText(name, "File name", 100);
        if (n.indexOf('/') >= 0 || n.indexOf('\\') >= 0 || n.indexOf("..") >= 0 || !n.matches("[A-Za-z0-9._ -]+")) {
            throw new ValidationException("Unsafe file name");
        }
        return n;
    }
}
