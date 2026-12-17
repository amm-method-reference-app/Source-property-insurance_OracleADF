package com.example.pins.svc;

import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.FinanceRules;
import com.example.pins.rules.LedgerRules;
import com.example.pins.rules.Money;
import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Reinsurance cessions, commissions, refunds (request/approve), payment plans, recoveries. All atomic with audit. */
public class FinanceService {
    private final Db db; private final AuthService auth;
    public FinanceService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    private static long scalar(Connection c, String sql, long a) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try { ps.setLong(1, a); ResultSet rs = ps.executeQuery(); if (!rs.next()) { throw new ValidationException("Record not found"); } return rs.getLong(1); } finally { ps.close(); }
    }

    /** Cedes a BOUND/ACTIVE policy to a treaty. One cession per policy and treaty (unique constraint). */
    public long cedePolicy(final String token, final long policyId, final long treatyId) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "UW_ADMIN");
                PreparedStatement ps = c.prepareStatement("SELECT p.sum_insured,p.premium,p.status,t.retention,t.cession_bp,t.active_flag FROM pins_policy p, pins_treaty t WHERE p.policy_id=? AND t.treaty_id=?");
                long si, prem, ret, bp;
                try {
                    ps.setLong(1, policyId); ps.setLong(2, treatyId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy or treaty not found"); }
                    if (!"BOUND".equals(rs.getString(3)) && !"ACTIVE".equals(rs.getString(3))) { throw new ValidationException("Only BOUND or ACTIVE policies can be ceded"); }
                    if (!"Y".equals(rs.getString(6))) { throw new ValidationException("Treaty is inactive"); }
                    si = rs.getLong(1); prem = rs.getLong(2); ret = rs.getLong(4); bp = rs.getLong(5);
                } finally { ps.close(); }
                long[] cede = FinanceRules.cede(si, prem, ret, bp);
                if (cede[0] == 0) { throw new ValidationException("Sum insured does not exceed the treaty retention; nothing to cede"); }
                long id = Db.nextId(c);
                PreparedStatement ins = c.prepareStatement("INSERT INTO pins_cession(cession_id,policy_id,treaty_id,ceded_si,ceded_premium) VALUES (?,?,?,?,?)");
                try {
                    ins.setLong(1, id); ins.setLong(2, policyId); ins.setLong(3, treatyId); ins.setLong(4, cede[0]); ins.setLong(5, cede[1]); ins.executeUpdate();
                } catch (SQLException e) {
                    if (e.getErrorCode() == 1) { throw new ValidationException("Policy already ceded to this treaty"); }
                    throw e;
                } finally { ins.close(); }
                if (cede[1] > 0) { LedgerService.post(c, "CESSION", id, "ceded premium policy " + policyId, LedgerRules.pair(LedgerRules.CEDED_PREMIUM, LedgerRules.REINSURANCE_PAYABLE, cede[1])); }
                AuditService.record(c, uid, "CESSION", String.valueOf(id), "CEDE", "OK", "policy " + policyId + " treaty " + treatyId);
                return id;
            }
        });
    }

    public List<String[]> treaties(final String token) {
        return rows(token, "UW_ADMIN", "SELECT treaty_id,name,retention,cession_bp,active_flag FROM pins_treaty ORDER BY treaty_id", 5);
    }

    public List<String[]> cessions(final String token) {
        return rows(token, "UW_ADMIN", "SELECT * FROM (SELECT cession_id,policy_id,treaty_id,ceded_si,ceded_premium FROM pins_cession ORDER BY cession_id DESC) WHERE ROWNUM <= 200", 5);
    }

    /** One refund: {id, invoice id, amount, reason, status}. */
    public String[] findRefund(final String token, final long refundId) {
        for (String[] r : rows(token, "BILLING_WRITE", "SELECT refund_id,invoice_id,amount,reason,status FROM pins_refund WHERE refund_id=" + refundId, 5)) { return r; }
        throw new ValidationException("Refund not found");
    }

    public List<String[]> commissions(final String token) {
        return rows(token, "BILLING_WRITE", "SELECT * FROM (SELECT commission_id,policy_id,agent_id,amount,status FROM pins_commission ORDER BY commission_id) WHERE ROWNUM <= 200", 5);
    }

    public List<String[]> recoveries(final String token) {
        return rows(token, "CLAIM_WRITE", "SELECT * FROM (SELECT recovery_id,claim_id,kind,expected,received,status FROM pins_recovery ORDER BY recovery_id) WHERE ROWNUM <= 200", 6);
    }

    public List<String[]> refunds(final String token) {
        return rows(token, "BILLING_WRITE", "SELECT * FROM (SELECT refund_id,invoice_id,amount,reason,status FROM pins_refund ORDER BY refund_id DESC) WHERE ROWNUM <= 200", 5);
    }

    private List<String[]> rows(final String token, final String perm, final String sql, final int cols) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, perm);
                PreparedStatement ps = c.prepareStatement(sql);
                try {
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { String[] r = new String[cols]; for (int i = 0; i < cols; i++) { r[i] = rs.getString(i + 1); } out.add(r); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    /** Accrues commission once per active policy at the configured rate for the agent who created the first event. */
    public int accrueCommissions(final String token) {
        return db.inTx(new Db.Work<Integer>() {
            public Integer run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                long bp = auth.cfgInt(c, "commission.bp", 1000);
                PreparedStatement ps = c.prepareStatement("SELECT policy_id,premium FROM pins_policy p WHERE status='ACTIVE' AND NOT EXISTS (SELECT 1 FROM pins_commission k WHERE k.policy_id=p.policy_id)");
                int n = 0;
                try {
                    ResultSet rs = ps.executeQuery();
                    while (rs.next()) {
                        long amt = FinanceRules.commission(rs.getLong(2), bp), cid = Db.nextId(c);
                        PreparedStatement ins = c.prepareStatement("INSERT INTO pins_commission(commission_id,policy_id,agent_id,amount) VALUES (?,?,?,?)");
                        try { ins.setLong(1, cid); ins.setLong(2, rs.getLong(1)); ins.setLong(3, uid); ins.setLong(4, amt); ins.executeUpdate(); n++; } finally { ins.close(); }
                        if (amt > 0) { LedgerService.post(c, "COMMISSION", cid, "commission accrued", LedgerRules.pair(LedgerRules.COMMISSION_EXPENSE, LedgerRules.COMMISSION_PAYABLE, amt)); }
                    }
                } finally { ps.close(); }
                AuditService.record(c, uid, "COMMISSION", "BATCH", "ACCRUE", "OK", n + " accrued");
                return n;
            }
        });
    }

    public void markCommissionPaid(final String token, final long commissionId) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                long amt = scalar(c, "SELECT amount FROM pins_commission WHERE commission_id=? AND status='ACCRUED' FOR UPDATE", commissionId);
                PreparedStatement ps = c.prepareStatement("UPDATE pins_commission SET status='PAID' WHERE commission_id=? AND status='ACCRUED'");
                try { ps.setLong(1, commissionId); if (ps.executeUpdate() != 1) { throw new ValidationException("Commission not found or already paid"); } } finally { ps.close(); }
                if (amt > 0) { LedgerService.post(c, "COMMISSION", commissionId, "commission paid", LedgerRules.pair(LedgerRules.COMMISSION_PAYABLE, LedgerRules.CASH, amt)); }
                AuditService.record(c, uid, "COMMISSION", String.valueOf(commissionId), "PAY", "OK", null);
                return null;
            }
        });
    }

    /** Refund request by billing; approval needs REFUND_APPROVE and a different user (four-eyes). */
    public long requestRefund(final String token, final long invoiceId, final long amount, final String reason) {
        final String why = Validators.requireText(reason, "Reason", 200);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                long paid = scalar(c, "SELECT amount_paid FROM pins_invoice WHERE invoice_id=? FOR UPDATE", invoiceId);
                long done = scalar(c, "SELECT NVL(SUM(amount),0) FROM pins_refund WHERE invoice_id=? AND status<>'REJECTED'", invoiceId);
                FinanceRules.checkRefund(amount, paid, done, auth.cfgInt(c, "refund.max.cents", 10000000));
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_refund(refund_id,invoice_id,amount,reason,requested_by) VALUES (?,?,?,?,?)");
                try { ps.setLong(1, id); ps.setLong(2, invoiceId); ps.setLong(3, amount); ps.setString(4, why); ps.setLong(5, uid); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "REFUND", String.valueOf(id), "REQUEST", "OK", String.valueOf(amount));
                return id;
            }
        });
    }

    public void decideRefund(final String token, final long refundId, final boolean approve) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "REFUND_APPROVE");
                PreparedStatement ps = c.prepareStatement("SELECT requested_by,status,invoice_id,amount FROM pins_refund WHERE refund_id=? FOR UPDATE");
                long invoice, amount;
                try {
                    ps.setLong(1, refundId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Refund not found"); }
                    if (!"REQUESTED".equals(rs.getString(2))) { throw new ValidationException("Refund already decided"); }
                    if (rs.getLong(1) == uid) { throw new AccessDeniedException("Requester cannot approve their own refund"); }
                    invoice = rs.getLong(3); amount = rs.getLong(4);
                } finally { ps.close(); }
                PreparedStatement up = c.prepareStatement("UPDATE pins_refund SET status=?, decided_by=? WHERE refund_id=?");
                try { up.setString(1, approve ? "APPROVED" : "REJECTED"); up.setLong(2, uid); up.setLong(3, refundId); up.executeUpdate(); } finally { up.close(); }
                if (approve) {
                    PreparedStatement inv = c.prepareStatement("UPDATE pins_invoice SET amount_paid=amount_paid-?, status=CASE WHEN status='PAID' THEN 'OPEN' ELSE status END WHERE invoice_id=?");
                    try { inv.setLong(1, amount); inv.setLong(2, invoice); inv.executeUpdate(); } finally { inv.close(); }
                    LedgerService.post(c, "REFUND", refundId, "premium refund", LedgerRules.pair(LedgerRules.REVENUE, LedgerRules.CASH, amount));
                }
                AuditService.record(c, uid, "REFUND", String.valueOf(refundId), approve ? "APPROVE" : "REJECT", "OK", null);
                return null;
            }
        });
    }

    /** Splits an unpaid invoice into installments; exact sum is guaranteed. One plan per invoice. */
    public long createPlan(final String token, final long invoiceId, final int installments) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT amount_due,amount_paid,status FROM pins_invoice WHERE invoice_id=? FOR UPDATE");
                long balance;
                try {
                    ps.setLong(1, invoiceId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Invoice not found"); }
                    if ("PAID".equals(rs.getString(3))) { throw new ValidationException("Invoice already paid"); }
                    balance = rs.getLong(1) - rs.getLong(2);
                } finally { ps.close(); }
                long[] parts = FinanceRules.splitInstallments(balance, installments);
                long planId = Db.nextId(c);
                PreparedStatement pl = c.prepareStatement("INSERT INTO pins_pay_plan(plan_id,invoice_id,installments) VALUES (?,?,?)");
                try {
                    pl.setLong(1, planId); pl.setLong(2, invoiceId); pl.setInt(3, installments); pl.executeUpdate();
                } catch (SQLException e) {
                    if (e.getErrorCode() == 1) { throw new ValidationException("Invoice already has a payment plan"); }
                    throw e;
                } finally { pl.close(); }
                for (int i = 0; i < parts.length; i++) {
                    PreparedStatement in = c.prepareStatement("INSERT INTO pins_installment(inst_id,plan_id,seq_no,amount,due_date) VALUES (?,?,?,?,TRUNC(SYSDATE)+?)");
                    try { in.setLong(1, Db.nextId(c)); in.setLong(2, planId); in.setInt(3, i + 1); in.setLong(4, parts[i]); in.setInt(5, 30 * (i + 1)); in.executeUpdate(); } finally { in.close(); }
                }
                AuditService.record(c, uid, "PAYPLAN", String.valueOf(planId), "CREATE", "OK", installments + " installments of invoice " + invoiceId);
                return planId;
            }
        });
    }

    public List<String[]> installments(final String token, final long planId) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "BILLING_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT inst_id,seq_no,amount,paid_flag FROM pins_installment WHERE plan_id=? ORDER BY seq_no");
                try {
                    ps.setLong(1, planId);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    public long openRecovery(final String token, final long claimId, final String kind, final long expected) {
        if (!"SUBROGATION".equals(kind) && !"SALVAGE".equals(kind)) { throw new ValidationException("Kind must be SUBROGATION or SALVAGE"); }
        Money.requirePositive(expected);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                if (scalar(c, "SELECT COUNT(*) FROM pins_claim WHERE claim_id=?", claimId) != 1) { throw new ValidationException("Claim not found"); }
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_recovery(recovery_id,claim_id,kind,expected) VALUES (?,?,?,?)");
                try { ps.setLong(1, id); ps.setLong(2, claimId); ps.setString(3, kind); ps.setLong(4, expected); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "RECOVERY", String.valueOf(id), "OPEN", "OK", kind);
                return id;
            }
        });
    }

    public void receiveRecovery(final String token, final long recoveryId, final long incoming) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT expected,received,status FROM pins_recovery WHERE recovery_id=? FOR UPDATE");
                long exp, rec;
                try {
                    ps.setLong(1, recoveryId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Recovery not found"); }
                    if (!"OPEN".equals(rs.getString(3))) { throw new ValidationException("Recovery is closed"); }
                    exp = rs.getLong(1); rec = rs.getLong(2);
                } finally { ps.close(); }
                FinanceRules.checkRecoveryReceipt(exp, rec, incoming);
                PreparedStatement up = c.prepareStatement("UPDATE pins_recovery SET received=received+?, status=CASE WHEN received+?=expected THEN 'CLOSED' ELSE status END WHERE recovery_id=?");
                try { up.setLong(1, incoming); up.setLong(2, incoming); up.setLong(3, recoveryId); up.executeUpdate(); } finally { up.close(); }
                LedgerService.post(c, "RECOVERY", recoveryId, "recovery received", LedgerRules.pair(LedgerRules.CASH, LedgerRules.RECOVERIES, incoming));
                AuditService.record(c, uid, "RECOVERY", String.valueOf(recoveryId), "RECEIVE", "OK", String.valueOf(incoming));
                return null;
            }
        });
    }
}
