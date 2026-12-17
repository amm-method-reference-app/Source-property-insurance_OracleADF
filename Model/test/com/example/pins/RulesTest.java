package com.example.pins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.Money;
import com.example.pins.rules.PasswordHasher;
import com.example.pins.rules.PolicyStatus;
import com.example.pins.rules.RatingEngine;
import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.util.Date;
import org.junit.Test;

/** Pure-rules tests: no database needed. */
public class RulesTest {
    @Test public void moneyParsesAndFormats() {
        assertEquals(12345L, Money.parse("123.45"));
        assertEquals(12350L, Money.parse("123.5"));
        assertEquals(500L, Money.parse("5"));
        assertEquals("123.05", Money.format(12305L));
        assertEquals("-0.99", Money.format(-99L));
    }

    @Test(expected = ValidationException.class) public void moneyRejectsGarbage() { Money.parse("12.345"); }
    @Test(expected = ValidationException.class) public void moneyRejectsNegative() { Money.parse("-1"); }
    @Test(expected = ValidationException.class) public void zeroAmountRejected() { Money.requirePositive(0); }

    @Test public void roundsHalfUp() { assertEquals(2L, Money.applyBasisPoints(5714, 35)); }

    @Test public void legalTransitions() {
        PolicyStatus.QUOTE.requireTransition(PolicyStatus.BOUND);
        PolicyStatus.BOUND.requireTransition(PolicyStatus.ACTIVE);
        PolicyStatus.CANCELLED.requireTransition(PolicyStatus.ACTIVE);
    }

    @Test public void illegalTransitionsRejected() {
        try { PolicyStatus.QUOTE.requireTransition(PolicyStatus.ACTIVE); fail(); } catch (ValidationException expected) { /* ok */ }
        try { PolicyStatus.EXPIRED.requireTransition(PolicyStatus.ACTIVE); fail(); } catch (ValidationException expected) { /* ok */ }
        try { PolicyStatus.ACTIVE.requireTransition(PolicyStatus.BOUND); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void ratingBrickBaseline() {
        // 20,000.00 sum insured, brick (100%), built 2000 vs 2026 = age 26 (100%), deductible 1% (95%): 7000 * 0.95
        RatingEngine.Result r = RatingEngine.rate(2000000L, 20000L, "BRICK", 2000, 2026, false, Long.MAX_VALUE);
        assertEquals(6650L, r.premium);
        assertFalse(r.referral);
    }

    @Test public void ratingWoodFloodOldIsReferred() {
        RatingEngine.Result r = RatingEngine.rate(2000000L, 0L, "WOOD", 1900, 2026, true, Long.MAX_VALUE);
        assertTrue(r.referral);
        assertTrue(r.premium > 7000L);
    }

    @Test public void largeSumReferred() {
        assertTrue(RatingEngine.rate(60000000L, 0L, "STEEL", 2020, 2026, false, 50000000L).referral);
    }

    @Test(expected = ValidationException.class) public void unknownConstruction() { RatingEngine.constructionFactorPercent("STRAW"); }
    @Test(expected = ValidationException.class) public void futureBuildYear() { RatingEngine.ageFactorPercent(2100, 2026); }
    @Test(expected = ValidationException.class) public void deductibleNotBelowSum() { RatingEngine.deductibleCreditPercent(100, 100); }

    @Test public void passwordRoundTripUsesStoredSalt() {
        String salt = PasswordHasher.newSalt();
        String h = PasswordHasher.hash("correct horse 9".toCharArray(), salt, 1000);
        assertTrue(PasswordHasher.verify("correct horse 9".toCharArray(), salt, 1000, h));
        assertFalse(PasswordHasher.verify("wrong horse 99".toCharArray(), salt, 1000, h));
        assertFalse(PasswordHasher.verify("correct horse 9".toCharArray(), PasswordHasher.newSalt(), 1000, h));
        assertFalse(PasswordHasher.verify("x".toCharArray(), null, 1000, h));
    }

    @Test public void saltsDiffer() { assertFalse(PasswordHasher.newSalt().equals(PasswordHasher.newSalt())); }

    @Test public void weakPasswordsRejected() {
        for (String p : new String[] {"short1", "onlyletterslong", "1234567890123"}) {
            try { PasswordHasher.requireStrong(p.toCharArray()); fail(p); } catch (ValidationException expected) { /* ok */ }
        }
        PasswordHasher.requireStrong("goodpass1234".toCharArray());
    }

    @Test public void csvEscaping() {
        assertEquals("plain", Validators.csv("plain"));
        assertEquals("\"a,b\"", Validators.csv("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", Validators.csv("say \"hi\""));
        assertEquals("\"line1\nline2\"", Validators.csv("line1\nline2"));
        assertEquals("'=SUM(A1)", Validators.csv("=SUM(A1)"));
        assertEquals("", Validators.csv(null));
    }

    @Test public void claimPaymentRules() {
        Validators.checkClaimPayment(100, 500, 1000, false);
        try { Validators.checkClaimPayment(0, 500, 1000, false); fail(); } catch (ValidationException expected) { /* ok */ }
        try { Validators.checkClaimPayment(600, 500, 1000, true); fail(); } catch (ValidationException expected) { /* ok */ }
        try { Validators.checkClaimPayment(1500, 2000, 1000, false); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        Validators.checkClaimPayment(1500, 2000, 1000, true);
    }

    @Test public void lossDateMustBeInsideTerm() {
        long day = 86400000L; Date now = new Date();
        Validators.requireLossWithinTerm(new Date(now.getTime() - day), new Date(now.getTime() - 10 * day), new Date(now.getTime() + 300 * day));
        try { Validators.requireLossWithinTerm(new Date(now.getTime() - 20 * day), new Date(now.getTime() - 10 * day), new Date(now.getTime() + day)); fail(); } catch (ValidationException expected) { /* ok */ }
        try { Validators.requireLossWithinTerm(new Date(now.getTime() + day), new Date(now.getTime() - 10 * day), new Date(now.getTime() + 5 * day)); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void fileNameSafety() {
        assertEquals("notes.txt", Validators.safeFileName("notes.txt"));
        for (String bad : new String[] {"../etc/passwd", "a\\b.txt", "x;rm.txt", ""}) {
            try { Validators.safeFileName(bad); fail(bad); } catch (ValidationException expected) { /* ok */ }
        }
    }

    @Test public void emailValidation() {
        assertEquals(null, Validators.optionalEmail(" "));
        assertEquals("a@example.invalid", Validators.optionalEmail("a@example.invalid"));
        try { Validators.optionalEmail("nope"); fail(); } catch (ValidationException expected) { /* ok */ }
    }
}
