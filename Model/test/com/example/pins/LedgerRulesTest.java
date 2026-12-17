package com.example.pins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.LedgerRules;
import com.example.pins.rules.ValidationException;
import org.junit.Test;

public class LedgerRulesTest {
    @Test public void pairIsBalanced() {
        LedgerRules.Line[] j = LedgerRules.pair(LedgerRules.CASH, LedgerRules.RECEIVABLE, 1250);
        LedgerRules.requireBalanced(j);
        assertEquals(1250, j[0].debit); assertEquals(0, j[0].credit);
        assertEquals(0, j[1].debit); assertEquals(1250, j[1].credit);
    }

    @Test public void pairRejectsZeroNegativeAndSameAccount() {
        try { LedgerRules.pair(LedgerRules.CASH, LedgerRules.RECEIVABLE, 0); fail(); } catch (ValidationException expected) { /* ok */ }
        try { LedgerRules.pair(LedgerRules.CASH, LedgerRules.RECEIVABLE, -5); fail(); } catch (ValidationException expected) { /* ok */ }
        try { LedgerRules.pair(LedgerRules.CASH, LedgerRules.CASH, 5); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void unbalancedJournalRejected() {
        LedgerRules.Line[] j = {new LedgerRules.Line(LedgerRules.CASH, 100, 0), new LedgerRules.Line(LedgerRules.REVENUE, 0, 99)};
        try { LedgerRules.requireBalanced(j); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void singleLineJournalRejected() {
        try { LedgerRules.requireBalanced(new LedgerRules.Line[] {new LedgerRules.Line(LedgerRules.CASH, 1, 0)}); fail(); } catch (ValidationException expected) { /* ok */ }
        try { LedgerRules.requireBalanced(null); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void lineNeedsExactlyOneSide() {
        for (long[] c : new long[][] {{0, 0}, {5, 5}, {-1, 0}}) {
            try { new LedgerRules.Line(LedgerRules.CASH, c[0], c[1]); fail(); } catch (ValidationException expected) { /* ok */ }
        }
    }

    @Test public void unknownAccountRejected() {
        assertTrue(LedgerRules.isKnownAccount("CASH")); assertFalse(LedgerRules.isKnownAccount("SUSPENSE"));
        try { new LedgerRules.Line("SUSPENSE", 1, 0); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void naturalBalanceDirection() {
        assertEquals(70, LedgerRules.naturalBalance(LedgerRules.CASH, 100, 30));
        assertEquals(70, LedgerRules.naturalBalance(LedgerRules.REVENUE, 30, 100));
        assertEquals(-5, LedgerRules.naturalBalance(LedgerRules.CLAIMS_PAID, 5, 10));
    }
}
