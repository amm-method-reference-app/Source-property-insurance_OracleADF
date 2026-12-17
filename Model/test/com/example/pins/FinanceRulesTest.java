package com.example.pins;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.FinanceRules;
import com.example.pins.rules.ValidationException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class FinanceRulesTest {
    @Test public void nothingCededBelowRetention() { assertArrayEquals(new long[] {0, 0}, FinanceRules.cede(1000, 50, 1000, 5000)); }

    @Test public void cessionOfExcess() {
        // SI 30M, retention 20M, 50% of 10M excess = 5M ceded; premium 30,000 * 5M/30M = 5,000
        assertArrayEquals(new long[] {5000000L, 5000L}, FinanceRules.cede(30000000L, 30000L, 20000000L, 5000));
    }

    @Test(expected = ValidationException.class) public void badCessionShare() { FinanceRules.cede(100, 1, 0, 0); }

    @Test public void installmentsSumExactly() {
        for (int n = 2; n <= 12; n++) {
            long[] p = FinanceRules.splitInstallments(100001L, n); long s = 0;
            for (long x : p) { s += x; }
            assertEquals(100001L, s); assertEquals(n, p.length);
            assertTrue(p[0] >= p[n - 1] && p[0] - p[n - 1] <= 1);
        }
    }

    @Test public void installmentLimits() {
        for (int bad : new int[] {1, 13}) { try { FinanceRules.splitInstallments(1000, bad); fail(); } catch (ValidationException expected) { /* ok */ } }
        try { FinanceRules.splitInstallments(3, 4); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void commissionRounds() { assertEquals(1234L, FinanceRules.commission(12340L, 1000)); assertEquals(1L, FinanceRules.commission(5L, 1000)); }

    @Test public void refundLimits() {
        FinanceRules.checkRefund(500, 1000, 400, 10000);
        for (long[] c : new long[][] {{0, 1000, 0, 10000}, {601, 1000, 400, 10000}, {5000, 9000, 0, 4000}}) {
            try { FinanceRules.checkRefund(c[0], c[1], c[2], c[3]); fail(); } catch (ValidationException expected) { /* ok */ }
        }
    }

    @Test public void recoveryReceiptCannotExceedExpected() {
        FinanceRules.checkRecoveryReceipt(1000, 400, 600);
        try { FinanceRules.checkRecoveryReceipt(1000, 400, 601); fail(); } catch (ValidationException expected) { /* ok */ }
        try { FinanceRules.checkRecoveryReceipt(1000, 0, 0); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void templateRendering() {
        Map<String, String> v = new HashMap<String, String>(); v.put("customer", "Ann"); v.put("policy_no", "POL1");
        assertEquals("Dear Ann, POL1.", FinanceRules.render("Dear {{customer}}, {{ policy_no }}.", v));
        try { FinanceRules.render("Hi {{nobody}}", v); fail(); } catch (ValidationException expected) { /* ok */ }
        try { FinanceRules.render("Hi {{customer", v); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void moratoriumBoundariesInclusive() {
        Date s = new Date(1000000L), e = new Date(2000000L);
        assertTrue(FinanceRules.inMoratorium(s, s, e)); assertTrue(FinanceRules.inMoratorium(e, s, e));
        assertFalse(FinanceRules.inMoratorium(new Date(999999L), s, e)); assertFalse(FinanceRules.inMoratorium(new Date(2000001L), s, e));
    }
}
