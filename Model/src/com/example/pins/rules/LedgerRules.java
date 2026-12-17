package com.example.pins.rules;

/** Double-entry ledger rules. Pure functions: accounts, balanced journals, no datastore access. */
public final class LedgerRules {
    public static final String CASH = "CASH";
    public static final String RECEIVABLE = "PREMIUM_RECEIVABLE";
    public static final String REVENUE = "PREMIUM_REVENUE";
    public static final String CLAIMS_PAID = "CLAIMS_PAID";
    public static final String RECOVERIES = "RECOVERIES";
    public static final String COMMISSION_EXPENSE = "COMMISSION_EXPENSE";
    public static final String COMMISSION_PAYABLE = "COMMISSION_PAYABLE";
    public static final String CEDED_PREMIUM = "CEDED_PREMIUM_EXPENSE";
    public static final String REINSURANCE_PAYABLE = "REINSURANCE_PAYABLE";

    public static final String[] ACCOUNTS = {CASH, RECEIVABLE, REVENUE, CLAIMS_PAID, RECOVERIES, COMMISSION_EXPENSE, COMMISSION_PAYABLE, CEDED_PREMIUM, REINSURANCE_PAYABLE};

    /** One side of a journal: exactly one of debit/credit is non-zero. */
    public static final class Line {
        public final String account; public final long debit; public final long credit;
        public Line(String account, long debit, long credit) {
            if (!isKnownAccount(account)) { throw new ValidationException("Unknown ledger account " + account); }
            if (debit < 0 || credit < 0) { throw new ValidationException("Ledger amounts cannot be negative"); }
            if ((debit == 0) == (credit == 0)) { throw new ValidationException("A ledger line must carry exactly one of debit or credit"); }
            this.account = account; this.debit = debit; this.credit = credit;
        }
    }

    private LedgerRules() { }

    public static boolean isKnownAccount(String account) {
        for (String a : ACCOUNTS) { if (a.equals(account)) { return true; } }
        return false;
    }

    /** A two-line journal moving {@code amount} from the credit account to the debit account. */
    public static Line[] pair(String debitAccount, String creditAccount, long amount) {
        Money.requirePositive(amount);
        if (debitAccount.equals(creditAccount)) { throw new ValidationException("Debit and credit accounts must differ"); }
        return new Line[] {new Line(debitAccount, amount, 0), new Line(creditAccount, 0, amount)};
    }

    public static void requireBalanced(Line[] lines) {
        if (lines == null || lines.length < 2) { throw new ValidationException("A journal needs at least two lines"); }
        long d = 0, c = 0;
        for (Line l : lines) { d += l.debit; c += l.credit; }
        if (d != c) { throw new ValidationException("Journal is out of balance: debits " + d + " credits " + c); }
    }

    /** Net balance of an account in its natural direction: assets and expenses debit-normal, the rest credit-normal. */
    public static long naturalBalance(String account, long debits, long credits) {
        boolean debitNormal = CASH.equals(account) || RECEIVABLE.equals(account) || CLAIMS_PAID.equals(account)
            || COMMISSION_EXPENSE.equals(account) || CEDED_PREMIUM.equals(account);
        return debitNormal ? debits - credits : credits - debits;
    }
}
