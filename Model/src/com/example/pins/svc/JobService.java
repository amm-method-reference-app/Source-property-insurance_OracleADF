package com.example.pins.svc;

import com.example.pins.rules.ValidationException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Repeatable batch jobs. Each run is logged in pins_job_run; failure leaves data unchanged and logs the error. */
public class JobService {
    public static final String[] JOBS = {"EXPIRE_POLICIES", "MARK_OVERDUE", "RENEWAL_QUOTES", "FRAUD_SCAN", "RESERVE_SWEEP", "LEDGER_CHECK"};
    private final Db db; private final AuthService auth;
    public JobService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    public int run(final String token, final String job) {
        boolean known = false;
        for (String j : JOBS) { known |= j.equals(job); }
        if (!known) { throw new ValidationException("Unknown job " + job); }
        final long runId = db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "JOB_RUN");
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_job_run(run_id,job_name,started_at,status) VALUES (?,?,SYSTIMESTAMP,'RUNNING')");
                try { ps.setLong(1, id); ps.setString(2, job); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "JOB", job, "START", "OK", null);
                return id;
            }
        });
        try {
            final int n = db.inTx(new Db.Work<Integer>() {
                public Integer run(Connection c) throws SQLException { return execute(c, job); }
            });
            finish(runId, "OK", n, null);
            return n;
        } catch (RuntimeException e) {
            finish(runId, "FAILED", 0, e.getMessage());
            throw e;
        }
    }

    private void finish(final long runId, final String status, final int n, final String msg) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                PreparedStatement ps = c.prepareStatement("UPDATE pins_job_run SET finished_at=SYSTIMESTAMP,status=?,rows_affected=?,message=? WHERE run_id=?");
                try { ps.setString(1, status); ps.setInt(2, n); ps.setString(3, msg == null ? null : (msg.length() > 400 ? msg.substring(0, 400) : msg)); ps.setLong(4, runId); ps.executeUpdate(); } finally { ps.close(); }
                return null;
            }
        });
    }

    private int update(Connection c, String sql) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try { return ps.executeUpdate(); } finally { ps.close(); }
    }

    int execute(Connection c, String job) throws SQLException {
        if ("EXPIRE_POLICIES".equals(job)) {
            return update(c, "UPDATE pins_policy SET status='EXPIRED', version_no=version_no+1 WHERE status='ACTIVE' AND expiry_date < TRUNC(SYSDATE)");
        }
        if ("MARK_OVERDUE".equals(job)) {
            return update(c, "UPDATE pins_invoice SET status='OVERDUE' WHERE status='OPEN' AND due_date < TRUNC(SYSDATE)");
        }
        if ("RENEWAL_QUOTES".equals(job)) {
            return update(c, "INSERT INTO pins_task(task_id,title,related_policy,due_date) SELECT pins_seq.NEXTVAL,'Renewal due for ' || policy_no,policy_id,expiry_date FROM pins_policy p "
                + "WHERE status='ACTIVE' AND expiry_date BETWEEN TRUNC(SYSDATE) AND TRUNC(SYSDATE)+45 AND NOT EXISTS (SELECT 1 FROM pins_task t WHERE t.related_policy=p.policy_id AND t.title LIKE 'Renewal due%' AND t.done_flag='N')");
        }
        if ("FRAUD_SCAN".equals(job)) {
            // Rule: more than 2 claims on one policy within the data set, or a payment above 80% of the sum insured.
            return update(c, "UPDATE pins_claim SET fraud_flag='Y' WHERE fraud_flag='N' AND status<>'CLOSED' AND (policy_id IN (SELECT policy_id FROM pins_claim GROUP BY policy_id HAVING COUNT(*)>2) "
                + "OR paid_amt > (SELECT sum_insured*0.8 FROM pins_policy p WHERE p.policy_id=pins_claim.policy_id))");
        }
        if ("LEDGER_CHECK".equals(job)) {
            int bad = LedgerService.unbalanced(c);
            if (bad > 0 || !LedgerService.totalsBalanced(c)) { throw new IllegalStateException("Ledger out of balance: " + bad + " unbalanced journals"); }
            return 0;
        }
        return update(c, "UPDATE pins_claim SET reserve_amt=0 WHERE status IN ('CLOSED','DENIED') AND reserve_amt>0");
    }

    public List<String[]> history(final String token) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "JOB_RUN");
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT run_id,job_name,status,rows_affected,message FROM pins_job_run ORDER BY run_id DESC) WHERE ROWNUM <= 100");
                try {
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
