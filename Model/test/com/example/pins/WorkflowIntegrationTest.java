package com.example.pins;

import static com.example.pins.TestSupport.ADMIN;
import static com.example.pins.TestSupport.F;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.ValidationException;
import com.example.pins.svc.AuthService;
import com.example.pins.svc.JobService;
import java.util.Date;
import org.junit.Before;
import org.junit.Test;

/** End-to-end business workflows against Oracle. Each test builds its own data, so any order and any number of runs work. */
public class WorkflowIntegrationTest {
    @Before public void needDb() { TestSupport.requireDatabase(); }

    private static int ledgerRows(String refType, long refId) { return F.ledger.entriesFor(ADMIN.token, refType, refId).size(); }

    private static long idOf(String username) {
        for (String[] r : F.admin.users(ADMIN.token)) { if (username.equals(r[1])) { return Long.parseLong(r[0]); } }
        throw new IllegalStateException("user not found " + username);
    }

    // ------------------------------------------------------------ customers and policies
    @Test public void duplicateCustomerRejectedIgnoringCase() {
        Date dob = new Date(System.currentTimeMillis() - 9500L * 86400000L);
        String name = "Dup " + TestSupport.unique("d");
        F.customers.create(ADMIN.token, name, null, null, dob);
        try { F.customers.create(ADMIN.token, name.toUpperCase(), null, null, dob); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void futureBirthDateRejected() {
        try { F.customers.create(ADMIN.token, "Future " + TestSupport.unique("f"), null, null, new Date(System.currentTimeMillis() + 86400000L)); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void quoteBindActivateIssuesInvoiceAndBalancedLedger() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        assertEquals("ACTIVE", F.policies.find(ADMIN.token, x.policyId)[2]);
        assertTrue(x.invoiceId > 0);
        assertEquals(2, ledgerRows("INVOICE", x.invoiceId));
        assertEquals(0, F.ledger.countUnbalancedJournals(ADMIN.token));
    }

    @Test public void illegalPolicyTransitionsRejectedAndReinstatementWorks() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        try { F.policies.bind(ADMIN.token, x.policyId); fail("an ACTIVE policy cannot be bound again"); } catch (ValidationException expected) { /* ok */ }
        F.policies.cancel(ADMIN.token, x.policyId, "customer request");
        try { F.policies.endorse(ADMIN.token, x.policyId, 10000000L); fail("a cancelled policy cannot be endorsed"); } catch (ValidationException expected) { /* ok */ }
        F.policies.reinstate(ADMIN.token, x.policyId, "paid in full");
        assertEquals("ACTIVE", F.policies.find(ADMIN.token, x.policyId)[2]);
    }

    @Test public void endorsementReRatesPremium() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long before = Long.parseLong(F.policies.find(ADMIN.token, x.policyId)[4]);
        F.policies.endorse(ADMIN.token, x.policyId, 10000000L);
        assertTrue(Long.parseLong(F.policies.find(ADMIN.token, x.policyId)[4]) < before);
    }

    @Test public void sumInsuredAbove120PercentOfReplacementValueRejected() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        try { F.policies.quote(ADMIN.token, x.propertyId, 24000001L, 100000L, new Date()); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void largeSumIsReferredAndOnlyAnUnderwriterCanDecide() {
        Date dob = new Date(System.currentTimeMillis() - 9100L * 86400000L);
        long cust = F.customers.create(ADMIN.token, "Big " + TestSupport.unique("b"), null, null, dob);
        long prop = F.customers.addProperty(ADMIN.token, cust, "9 Big Street", "Exampleton", "EX1", 2015, "STEEL", 90000000L, false);
        long pol = F.policies.quote(ADMIN.token, prop, 60000000L, 100000L, new Date());
        assertEquals("REFERRED", F.policies.find(ADMIN.token, pol)[2]);
        AuthService.Session agent = TestSupport.user("AGENT");
        try { F.policies.decideReferral(agent.token, pol, true, "no rights"); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        try { F.policies.bind(ADMIN.token, pol); fail("a referred policy cannot be bound"); } catch (ValidationException expected) { /* ok */ }
        F.policies.decideReferral(ADMIN.token, pol, true, "acceptable risk");
        assertEquals("QUOTE", F.policies.find(ADMIN.token, pol)[2]);
    }

    @Test public void moratoriumBlocksNewQuotesInItsRegion() {
        String region = "M" + TestSupport.unique("").substring(0, 3);
        Date dob = new Date(System.currentTimeMillis() - 9200L * 86400000L);
        long cust = F.customers.create(ADMIN.token, "Mor " + TestSupport.unique("m"), null, null, dob);
        long prop = F.customers.addProperty(ADMIN.token, cust, "1 Moratorium Rd", "Exampleton", region, 2010, "BRICK", 10000000L, false);
        F.admin.addMoratorium(ADMIN.token, region, new Date(System.currentTimeMillis() - 86400000L), new Date(System.currentTimeMillis() + 5L * 86400000L), "synthetic test moratorium");
        try { F.policies.quote(ADMIN.token, prop, 10000000L, 100000L, new Date()); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    // ------------------------------------------------------------ claims and money
    @Test public void claimOutsideTermOrOnCancelledPolicyRejected() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        try { F.claims.fnol(ADMIN.token, x.policyId, new Date(System.currentTimeMillis() - 400L * 86400000L), "too old"); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.claims.fnol(ADMIN.token, x.policyId, new Date(System.currentTimeMillis() + 86400000L), "future"); fail(); } catch (ValidationException expected) { /* ok */ }
        F.policies.cancel(ADMIN.token, x.policyId, "test");
        try { F.claims.fnol(ADMIN.token, x.policyId, new Date(System.currentTimeMillis() - 86400000L), "cancelled"); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void claimPaymentMovesReserveAndPaidAndPostsBalancedLedger() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 500000L);
        long pay = F.claims.pay(ADMIN.token, claim, 200000L);
        String[] row = F.claims.find(ADMIN.token, claim);
        assertEquals("INVESTIGATE", row[3]); assertEquals("300000", row[4]); assertEquals("200000", row[5]);
        assertEquals(2, ledgerRows("CLAIM_PAYMENT", pay));
        assertEquals(0, F.ledger.countUnbalancedJournals(ADMIN.token));
    }

    @Test public void paymentAboveReserveRollsBackClaimPaymentAndLedger() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 100000L);
        long cashBefore = TestSupport.balance("CASH");
        try { F.claims.pay(ADMIN.token, claim, 100001L); fail(); } catch (ValidationException expected) { /* ok */ }
        String[] row = F.claims.find(ADMIN.token, claim);
        assertEquals("100000", row[4]); assertEquals("0", row[5]);
        assertEquals(cashBefore, TestSupport.balance("CASH"));
    }

    @Test public void paymentAboveApprovalLimitNeedsAnAdministrator() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 5000000L);
        AuthService.Session adjuster = TestSupport.user("ADJUSTER");
        try { F.claims.pay(adjuster.token, claim, 3000000L); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        F.claims.pay(adjuster.token, claim, 2000000L);
        F.claims.pay(ADMIN.token, claim, 3000000L);
        assertEquals("0", F.claims.find(ADMIN.token, claim)[4]);
    }

    @Test public void zeroAndNegativePaymentsRejected() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 100000L);
        for (long bad : new long[] {0L, -1L}) { try { F.claims.pay(ADMIN.token, claim, bad); fail(); } catch (ValidationException expected) { /* ok */ } }
    }

    @Test public void claimLifecycleEnforcesTransitions() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 100000L);
        try { F.claims.close(ADMIN.token, claim); fail("cannot close before settle or deny"); } catch (ValidationException expected) { /* ok */ }
        F.claims.settle(ADMIN.token, claim);
        try { F.claims.setReserve(ADMIN.token, claim, 5L); fail("a settled claim is not workable"); } catch (ValidationException expected) { /* ok */ }
        F.claims.close(ADMIN.token, claim);
        assertEquals("0", F.claims.find(ADMIN.token, claim)[4]);
        try { F.claims.pay(ADMIN.token, claim, 1L); fail("a closed claim is not payable"); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void assignmentNeedsAnActiveAdjuster() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 1000L);
        AuthService.Session agent = TestSupport.user("AGENT");
        try { F.claims.assign(ADMIN.token, claim, idOf(agent.username)); fail(); } catch (ValidationException expected) { /* ok */ }
        AuthService.Session adjuster = TestSupport.user("ADJUSTER");
        F.claims.assign(ADMIN.token, claim, idOf(adjuster.username));
    }

    @Test public void recoveryCannotExceedExpectedAndPostsLedger() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long claim = TestSupport.claimWithReserve(x.policyId, 1000L);
        long rec = F.finance.openRecovery(ADMIN.token, claim, "SALVAGE", 50000L);
        F.finance.receiveRecovery(ADMIN.token, rec, 30000L);
        try { F.finance.receiveRecovery(ADMIN.token, rec, 20001L); fail(); } catch (ValidationException expected) { /* ok */ }
        F.finance.receiveRecovery(ADMIN.token, rec, 20000L);
        try { F.finance.receiveRecovery(ADMIN.token, rec, 1L); fail("a fully received recovery is closed"); } catch (ValidationException expected) { /* ok */ }
        assertEquals(4, ledgerRows("RECOVERY", rec));
    }

    // ------------------------------------------------------------ billing, refunds, plans, commissions, reinsurance
    @Test public void invoicePaymentRejectsOverpaymentAndZeroThenPostsLedger() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long due = Long.parseLong(F.billing.find(ADMIN.token, x.invoiceId)[2]);
        try { F.billing.pay(ADMIN.token, x.invoiceId, due + 1); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.billing.pay(ADMIN.token, x.invoiceId, 0L); fail(); } catch (ValidationException expected) { /* ok */ }
        long pay = F.billing.pay(ADMIN.token, x.invoiceId, due);
        assertEquals("PAID", F.billing.find(ADMIN.token, x.invoiceId)[4]);
        assertEquals(2, ledgerRows("INVOICE_PAYMENT", pay));
    }

    @Test public void refundNeedsADifferentApproverAndReopensTheInvoice() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long due = Long.parseLong(F.billing.find(ADMIN.token, x.invoiceId)[2]);
        F.billing.pay(ADMIN.token, x.invoiceId, due);
        AuthService.Session billing = TestSupport.user("BILLING");
        try { F.finance.requestRefund(billing.token, x.invoiceId, due + 1, "too much"); fail(); } catch (ValidationException expected) { /* ok */ }
        long refund = F.finance.requestRefund(billing.token, x.invoiceId, 1000L, "goodwill");
        try { F.finance.decideRefund(billing.token, refund, true); fail("billing lacks REFUND_APPROVE"); } catch (AccessDeniedException expected) { /* ok */ }
        F.finance.decideRefund(ADMIN.token, refund, true);
        String[] inv = F.billing.find(ADMIN.token, x.invoiceId);
        assertEquals(String.valueOf(due - 1000L), inv[3]); assertEquals("OPEN", inv[4]);
        try { F.finance.decideRefund(ADMIN.token, refund, false); fail("already decided"); } catch (ValidationException expected) { /* ok */ }
        assertEquals(2, ledgerRows("REFUND", refund));
    }

    @Test public void requesterCannotApproveOwnRefund() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long due = Long.parseLong(F.billing.find(ADMIN.token, x.invoiceId)[2]);
        F.billing.pay(ADMIN.token, x.invoiceId, due);
        long refund = F.finance.requestRefund(ADMIN.token, x.invoiceId, 500L, "self");
        try { F.finance.decideRefund(ADMIN.token, refund, true); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void paymentPlanSumsExactlyAndInstallmentsPayInOrder() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        long due = Long.parseLong(F.billing.find(ADMIN.token, x.invoiceId)[2]);
        long plan = F.finance.createPlan(ADMIN.token, x.invoiceId, 3);
        long sum = 0; String first = null, second = null;
        for (String[] r : F.finance.installments(ADMIN.token, plan)) {
            sum += Long.parseLong(r[2]);
            if ("1".equals(r[1])) { first = r[0]; } else if ("2".equals(r[1])) { second = r[0]; }
        }
        assertEquals(due, sum);
        try { F.finance.createPlan(ADMIN.token, x.invoiceId, 4); fail("one plan per invoice"); } catch (ValidationException expected) { /* ok */ }
        try { F.billing.payInstallment(ADMIN.token, Long.parseLong(second)); fail("installment 1 must be paid first"); } catch (ValidationException expected) { /* ok */ }
        F.billing.payInstallment(ADMIN.token, Long.parseLong(first));
        try { F.billing.payInstallment(ADMIN.token, Long.parseLong(first)); fail("already paid"); } catch (ValidationException expected) { /* ok */ }
        F.billing.payInstallment(ADMIN.token, Long.parseLong(second));
        assertFalse("PAID".equals(F.billing.find(ADMIN.token, x.invoiceId)[4]));
    }

    @Test public void commissionAccrualIsIdempotentAndLedgerStaysBalanced() {
        TestSupport.activePolicy();
        F.finance.accrueCommissions(ADMIN.token);
        assertEquals(0, F.finance.accrueCommissions(ADMIN.token));
        assertEquals(0, F.ledger.countUnbalancedJournals(ADMIN.token));
    }

    @Test public void cessionIsUniquePerPolicyAndTreaty() {
        Date dob = new Date(System.currentTimeMillis() - 9300L * 86400000L);
        long cust = F.customers.create(ADMIN.token, "Cede " + TestSupport.unique("c"), null, null, dob);
        long prop = F.customers.addProperty(ADMIN.token, cust, "5 Cession Ave", "Exampleton", "EX2", 2018, "STEEL", 90000000L, false);
        long pol = F.policies.quote(ADMIN.token, prop, 40000000L, 100000L, new Date());
        F.policies.bind(ADMIN.token, pol);
        long treaty = Long.parseLong(F.finance.treaties(ADMIN.token).get(0)[0]);
        assertTrue(F.finance.cedePolicy(ADMIN.token, pol, treaty) > 0);
        try { F.finance.cedePolicy(ADMIN.token, pol, treaty); fail(); } catch (ValidationException expected) { /* ok */ }
        assertEquals(0, F.ledger.countUnbalancedJournals(ADMIN.token));
    }

    // ------------------------------------------------------------ documents, letters, reports, jobs, audit
    @Test public void documentRoundTripAndUploadSafetyRules() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        byte[] data = "synthetic note".getBytes();
        long id = F.documents.upload(ADMIN.token, x.policyId, "note.txt", "text/plain", data);
        assertEquals("note.txt", F.documents.describe(ADMIN.token, id)[0]);
        assertEquals(new String(data), new String(F.documents.download(ADMIN.token, id)));
        assertEquals(1, F.documents.list(ADMIN.token, x.policyId).size());
        try { F.documents.upload(ADMIN.token, x.policyId, "../evil.txt", "text/plain", data); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.documents.upload(ADMIN.token, x.policyId, "a.exe", "application/x-msdownload", data); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.documents.upload(ADMIN.token, x.policyId, "big.txt", "text/plain", new byte[1024 * 1024 + 1]); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.documents.download(ADMIN.token, 0L); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void letterRendersFromTemplateAndUnknownTemplateRejected() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        F.admin.generateLetter(ADMIN.token, x.policyId, "WELCOME");
        assertTrue(F.admin.letters(ADMIN.token, x.policyId).get(0)[2].indexOf(x.policyNo) >= 0);
        try { F.admin.generateLetter(ADMIN.token, x.policyId, "NO_SUCH"); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void csvReportHasHeadersAndHandlesAnEmptyResult() {
        String csv = F.reports.csv(ADMIN.token, "POLICIES", "NO_SUCH_STATUS");
        assertTrue(csv.indexOf("POLICY_NO") >= 0);
        assertTrue(csv.indexOf("no rows match") >= 0);
        try { F.reports.csv(ADMIN.token, "NOPE", null); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void everyJobRunsAndTheLedgerCheckPasses() {
        for (String job : JobService.JOBS) { F.jobs.run(ADMIN.token, job); }
        assertEquals(0, F.jobs.run(ADMIN.token, "MARK_OVERDUE"));
        assertEquals(0, F.jobs.run(ADMIN.token, "RENEWAL_QUOTES"));
        try { F.jobs.run(ADMIN.token, "NOT_A_JOB"); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void businessChangesAreAudited() {
        TestSupport.Fixture x = TestSupport.activePolicy();
        boolean bound = false;
        for (String[] r : F.audit.search(ADMIN.token, "POLICY", "OK", 200)) { bound |= String.valueOf(x.policyId).equals(r[2]) && "BIND".equals(r[3]); }
        assertTrue(bound);
    }
}
