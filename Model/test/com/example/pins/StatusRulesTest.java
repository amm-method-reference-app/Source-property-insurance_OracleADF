package com.example.pins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.ClaimStatus;
import com.example.pins.rules.PolicyStatus;
import com.example.pins.rules.ValidationException;
import java.util.EnumSet;
import org.junit.Test;

/** Exhaustive state-transition matrices: every (from, to) pair is checked against the documented table. */
public class StatusRulesTest {
    @Test public void policyMatrix() {
        for (PolicyStatus from : PolicyStatus.values()) {
            for (PolicyStatus to : PolicyStatus.values()) {
                boolean legal = from.next().contains(to);
                try { from.requireTransition(to); assertTrue(from + "->" + to + " should be legal", legal); }
                catch (ValidationException e) { assertFalse(from + "->" + to + " should be illegal", legal); }
            }
        }
    }

    @Test public void policyTableMatchesBusinessRules() {
        assertEquals(EnumSet.of(PolicyStatus.REFERRED, PolicyStatus.BOUND, PolicyStatus.CANCELLED), PolicyStatus.QUOTE.next());
        assertEquals(EnumSet.of(PolicyStatus.QUOTE, PolicyStatus.CANCELLED), PolicyStatus.REFERRED.next());
        assertEquals(EnumSet.of(PolicyStatus.ACTIVE, PolicyStatus.CANCELLED), PolicyStatus.BOUND.next());
        assertEquals(EnumSet.of(PolicyStatus.CANCELLED, PolicyStatus.EXPIRED), PolicyStatus.ACTIVE.next());
        assertEquals(EnumSet.of(PolicyStatus.ACTIVE), PolicyStatus.CANCELLED.next());
        assertTrue(PolicyStatus.EXPIRED.next().isEmpty());
    }

    @Test public void claimMatrix() {
        for (ClaimStatus from : ClaimStatus.values()) {
            for (ClaimStatus to : ClaimStatus.values()) {
                boolean legal = from.next().contains(to);
                try { from.requireTransition(to); assertTrue(from + "->" + to + " should be legal", legal); }
                catch (ValidationException e) { assertFalse(from + "->" + to + " should be illegal", legal); }
            }
        }
    }

    @Test public void claimPayableAndWorkable() {
        assertTrue(ClaimStatus.OPEN.isPayable() && ClaimStatus.INVESTIGATE.isPayable() && ClaimStatus.SETTLED.isPayable());
        assertFalse(ClaimStatus.CLOSED.isPayable() || ClaimStatus.DENIED.isPayable());
        assertTrue(ClaimStatus.OPEN.isWorkable() && ClaimStatus.INVESTIGATE.isWorkable());
        assertFalse(ClaimStatus.SETTLED.isWorkable() || ClaimStatus.CLOSED.isWorkable() || ClaimStatus.DENIED.isWorkable());
    }

    @Test public void closedClaimIsTerminal() {
        assertTrue(ClaimStatus.CLOSED.next().isEmpty());
        try { ClaimStatus.CLOSED.requireTransition(ClaimStatus.OPEN); fail(); } catch (ValidationException expected) { /* ok */ }
    }
}
