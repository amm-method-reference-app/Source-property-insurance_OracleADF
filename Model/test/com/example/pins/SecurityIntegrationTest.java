package com.example.pins;

import static com.example.pins.TestSupport.ADMIN;
import static com.example.pins.TestSupport.F;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.ValidationException;
import com.example.pins.svc.AuthService;
import org.junit.Before;
import org.junit.Test;

/** Login, lockout, sessions and authorization against the real Oracle schema. Skipped when no database is configured. */
public class SecurityIntegrationTest {
    @Before public void needDb() { TestSupport.requireDatabase(); }

    private static long userId(String name) {
        for (String[] r : F.admin.users(ADMIN.token)) { if (name.equals(r[1])) { return Long.parseLong(r[0]); } }
        throw new IllegalStateException("user not listed: " + name);
    }

    private static void failFiveTimes(String username) {
        for (int i = 0; i < 5; i++) { try { F.auth.login(username, "bad-password-1".toCharArray()); } catch (AccessDeniedException ignored) { /* counting failures */ } }
    }

    @Test public void wrongPasswordDenied() {
        AuthService.Session u = TestSupport.user("AGENT");
        try { F.auth.login(u.username, "definitely-wrong-1".toCharArray()); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void unknownUserDenied() {
        try { F.auth.login(TestSupport.unique("nobody"), TestSupport.PW); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void lockoutAfterConfiguredFailuresRefusesTheCorrectPasswordToo() {
        AuthService.Session u = TestSupport.user("AGENT");
        failFiveTimes(u.username);
        try { F.auth.login(u.username, TestSupport.PW); fail("a locked account must refuse the right password"); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void adminResetUnlocksAccount() {
        AuthService.Session u = TestSupport.user("AGENT");
        failFiveTimes(u.username);
        F.auth.resetPassword(ADMIN.token, userId(u.username), TestSupport.PW);
        assertTrue(F.auth.login(u.username, TestSupport.PW).token.length() > 20);
    }

    @Test public void logoutEndsSession() {
        AuthService.Session u = TestSupport.user("AGENT");
        F.auth.logout(u.token);
        try { F.customers.search(u.token, null); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void missingOrInvalidTokenDenied() {
        try { F.customers.search(null, null); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        try { F.customers.search("0000", null); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void agentCannotPayClaimsReadAdminOrLedgerOrRunJobs() {
        AuthService.Session agent = TestSupport.user("AGENT");
        try { F.claims.pay(agent.token, 1, 100); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        try { F.admin.users(agent.token); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        try { F.ledger.trialBalance(agent.token); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        try { F.jobs.run(agent.token, "MARK_OVERDUE"); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void billingUserCannotWriteCustomers() {
        AuthService.Session billing = TestSupport.user("BILLING");
        try { F.customers.create(billing.token, "X " + TestSupport.unique("n"), null, null, new java.util.Date(0L)); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void deniedActionLeavesAuditRowWithoutSecrets() {
        AuthService.Session agent = TestSupport.user("AGENT");
        try { F.admin.users(agent.token); fail(); } catch (AccessDeniedException expected) { /* ok */ }
        boolean seen = false;
        for (String[] row : F.audit.search(ADMIN.token, "REQUEST", "DENIED", 200)) {
            seen |= row[5] != null && row[5].indexOf("ADMIN") >= 0;
            assertTrue(row[5] == null || row[5].toLowerCase().indexOf("password") < 0);
        }
        assertTrue(seen);
    }

    @Test public void weakPasswordRejectedOnChange() {
        AuthService.Session u = TestSupport.user("AGENT");
        try { F.auth.changePassword(u.token, TestSupport.PW, "short1".toCharArray()); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void changePasswordNeedsCurrentPasswordThenWorks() {
        AuthService.Session u = TestSupport.user("AGENT");
        try { F.auth.changePassword(u.token, "wrong-current-1".toCharArray(), "another-pass-123".toCharArray()); fail(); } catch (ValidationException expected) { /* ok */ }
        F.auth.changePassword(u.token, TestSupport.PW, "another-pass-123".toCharArray());
        assertEquals(u.username, F.auth.login(u.username, "another-pass-123".toCharArray()).username);
    }

    @Test public void administratorCannotDeactivateOwnAccount() {
        AuthService.Session admin = TestSupport.user("ADMIN");
        try { F.admin.setUserActive(admin.token, userId(admin.username), false); fail(); } catch (ValidationException expected) { /* ok */ }
    }

    @Test public void deactivatedUserCannotLogIn() {
        AuthService.Session u = TestSupport.user("AGENT");
        F.admin.setUserActive(ADMIN.token, userId(u.username), false);
        try { F.auth.login(u.username, TestSupport.PW); fail(); } catch (AccessDeniedException expected) { /* ok */ }
    }

    @Test public void newUserNameMustBeUniqueAndWellFormed() {
        AuthService.Session u = TestSupport.user("AGENT");
        try { F.admin.createUser(ADMIN.token, u.username, "AGENT"); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.admin.createUser(ADMIN.token, "Bad Name!", "AGENT"); fail(); } catch (ValidationException expected) { /* ok */ }
        try { F.admin.createUser(ADMIN.token, TestSupport.unique("r").toLowerCase(), "NO_SUCH_ROLE"); fail(); } catch (ValidationException expected) { /* ok */ }
    }
}
