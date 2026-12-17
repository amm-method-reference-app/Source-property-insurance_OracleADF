package com.example.pins.am;

import com.example.pins.svc.AdminService;
import com.example.pins.svc.AuditService;
import com.example.pins.svc.AuthService;
import com.example.pins.svc.BillingService;
import com.example.pins.svc.ClaimService;
import com.example.pins.svc.CustomerService;
import com.example.pins.svc.Db;
import com.example.pins.svc.DocumentService;
import com.example.pins.svc.FinanceService;
import com.example.pins.svc.JobService;
import com.example.pins.svc.LedgerService;
import com.example.pins.svc.PolicyService;
import com.example.pins.svc.ReportService;

/**
 * Exposed to ADF as a POJO data control (Create Data Control > Bean). Holds the wired services; the web tier keeps
 * the session token in its own session-scoped bean and passes it on every call, so authorization is enforced in the services.
 */
public class PinsFacade {
    public final AuthService auth; public final CustomerService customers; public final PolicyService policies;
    public final ClaimService claims; public final BillingService billing; public final JobService jobs;
    public final FinanceService finance; public final AdminService admin; public final LedgerService ledger;
    public final ReportService reports; public final DocumentService documents; public final AuditService audit;
    private final Db db;

    private static volatile PinsFacade shared;

    /** Container-wide instance: a JNDI DataSource inside WebLogic, or -Dpins.config / PINS_CONFIG for standalone use. */
    public static PinsFacade shared() {
        if (shared == null) {
            synchronized (PinsFacade.class) {
                if (shared == null) {
                    String path = System.getProperty("pins.config", System.getenv("PINS_CONFIG"));
                    shared = path != null ? new PinsFacade(path) : new PinsFacade(Db.fromJndi(Db.DEFAULT_JNDI));
                }
            }
        }
        return shared;
    }

    public PinsFacade(String configPath) { this(new Db(configPath)); }

    public PinsFacade(Db database) {
        this.db = database;
        this.auth = new AuthService(db);
        this.customers = new CustomerService(db, auth);
        this.policies = new PolicyService(db, auth);
        this.claims = new ClaimService(db, auth);
        this.billing = new BillingService(db, auth);
        this.jobs = new JobService(db, auth);
        this.reports = new ReportService(db, auth);
        this.documents = new DocumentService(db, auth);
        this.audit = new AuditService(db, auth);
        this.finance = new FinanceService(db, auth);
        this.admin = new AdminService(db, auth);
        this.ledger = new LedgerService(db, auth);
    }

    /** Connection status for the dashboard: returns "OK" or the failure text; never throws. */
    public String connectionStatus() {
        try { db.inTx(new Db.Work<Void>() { public Void run(java.sql.Connection c) { return null; } }); return "OK"; }
        catch (RuntimeException e) { return "UNAVAILABLE: " + e.getMessage(); }
    }
}


