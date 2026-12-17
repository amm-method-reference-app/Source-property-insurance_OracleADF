package com.example.pins;

import com.example.pins.am.PinsFacade;
import com.example.pins.svc.AuthService;
import java.util.Date;
import java.util.UUID;
import org.junit.Assume;

/**
 * Shared set-up for the Oracle integration tests. Nothing here depends on fixed database ids and every test can run
 * repeatedly: each run creates uniquely named users, customers, properties and policies through the services.
 *
 * Needs (otherwise the integration tests are SKIPPED, never failed):
 *   -Dpins.config=config/pins.properties, and PINS_DEMO_PASSWORD (any value that passes the password rule; used for all test users).
 *   PINS_TEST_ADMIN (optional, default demo05): a seeded ADMIN user whose password was set by tools.ProvisionUsers.
 */
public final class TestSupport {
    public static final PinsFacade F;
    public static final char[] PW;
    public static final AuthService.Session ADMIN;
    static {
        String cfg = System.getProperty("pins.config"), p = System.getenv("PINS_DEMO_PASSWORD");
        boolean ready = cfg != null && cfg.length() > 0 && !cfg.startsWith("${") && p != null && p.length() > 0;
        F = ready ? new PinsFacade(cfg) : null;
        PW = ready ? p.toCharArray() : null;
        String admin = System.getenv("PINS_TEST_ADMIN");
        ADMIN = ready ? F.auth.login(admin == null ? "demo05" : admin, PW) : null;
    }

    private TestSupport() { }

    public static void requireDatabase() { Assume.assumeTrue("integration config not provided (-Dpins.config and PINS_DEMO_PASSWORD)", F != null); }

    public static String unique(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /** Creates an active user with the given role and returns a signed-in session. */
    public static AuthService.Session user(String role) {
        String name = unique("t").toLowerCase();
        long id = F.admin.createUser(ADMIN.token, name, role);
        F.auth.resetPassword(ADMIN.token, id, PW);
        return F.auth.login(name, PW);
    }

    /** Ids of the rows created for one test. */
    public static final class Fixture {
        public long customerId, propertyId, policyId, invoiceId;
        public String policyNo;
    }

    /** Customer, property (200,000.00), quote, bind, activate. Uses ADMIN so one fixture can serve any test. */
    public static Fixture activePolicy() {
        Fixture x = new Fixture();
        Date dob = new Date(System.currentTimeMillis() - 9000L * 86400000L);
        x.customerId = F.customers.create(ADMIN.token, "Fixture " + unique("c"), "f@example.invalid", "555-0100", dob);
        x.propertyId = F.customers.addProperty(ADMIN.token, x.customerId, "1 Test Lane", "Exampleton", "EX0", 2005, "BRICK", 20000000L, false);
        x.policyId = F.policies.quote(ADMIN.token, x.propertyId, 20000000L, 100000L, new Date(System.currentTimeMillis() - 5L * 86400000L));
        F.policies.bind(ADMIN.token, x.policyId);
        F.policies.activate(ADMIN.token, x.policyId);
        x.invoiceId = F.billing.invoiceForPolicy(ADMIN.token, x.policyId);
        x.policyNo = F.policies.find(ADMIN.token, x.policyId)[1];
        return x;
    }

    /** Opens a claim on an active policy and gives it a reserve in cents. */
    public static long claimWithReserve(long policyId, long reserveCents) {
        long claim = F.claims.fnol(ADMIN.token, policyId, new Date(System.currentTimeMillis() - 86400000L), "Synthetic loss " + unique("l"));
        F.claims.setReserve(ADMIN.token, claim, reserveCents);
        return claim;
    }

    /** Natural balance of one ledger account in cents (0 when the account has no entries). */
    public static long balance(String account) {
        for (String[] r : F.ledger.trialBalance(ADMIN.token)) { if (account.equals(r[0])) { return Long.parseLong(r[3]); } }
        return 0L;
    }
}
