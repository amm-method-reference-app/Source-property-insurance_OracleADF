package com.example.pins.svc;

import com.example.pins.rules.ClaimStatus;
import com.example.pins.rules.LedgerRules;
import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class ClaimService {
    private final Db db; private final AuthService auth;
    public ClaimService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    /** First notice of loss. Policy must be ACTIVE and the loss inside the term. */
    public long fnol(final String token, final long policyId, final java.util.Date lossDate, final String description) {
        final String d = Validators.requireText(description, "Description", 400);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT status,effective_date,expiry_date FROM pins_policy WHERE policy_id=?");
                try {
                    ps.setLong(1, policyId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy not found"); }
                    if (!"ACTIVE".equals(rs.getString(1))) { throw new ValidationException("Claims can only be lodged against ACTIVE policies"); }
                    Validators.requireLossWithinTerm(lossDate, rs.getDate(2), rs.getDate(3));
                } finally { ps.close(); }
                long id = Db.nextId(c);
                PreparedStatement ins = c.prepareStatement("INSERT INTO pins_claim(claim_id,claim_no,policy_id,loss_date,description,status) VALUES (?,?,?,?,?,'OPEN')");
                try {
                    ins.setLong(1, id); ins.setString(2, "CLM" + String.format("%07d", id % 10000000)); ins.setLong(3, policyId);
                    ins.setDate(4, new java.sql.Date(lossDate.getTime())); ins.setString(5, d); ins.executeUpdate();
                } finally { ins.close(); }
                AuditService.record(c, uid, "CLAIM", String.valueOf(id), "FNOL", "OK", null);
                return id;
            }
        });
    }

    private static ClaimStatus lock(Connection c, long claimId) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT status FROM pins_claim WHERE claim_id=? FOR UPDATE");
        try {
            ps.setLong(1, claimId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) { throw new ValidationException("Claim not found"); }
            return ClaimStatus.valueOf(rs.getString(1));
        } finally { ps.close(); }
    }

    public void assign(final String token, final long claimId, final long adjusterId) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                if (!lock(c, claimId).isWorkable()) { throw new ValidationException("Claim is already finalised"); }
                PreparedStatement chk = c.prepareStatement("SELECT COUNT(*) FROM pins_user WHERE user_id=? AND role_code='ADJUSTER' AND active_flag='Y'");
                try {
                    chk.setLong(1, adjusterId); ResultSet rs = chk.executeQuery(); rs.next();
                    if (rs.getInt(1) != 1) { throw new ValidationException("Assignee must be an active adjuster"); }
                } finally { chk.close(); }
                PreparedStatement ps = c.prepareStatement("UPDATE pins_claim SET adjuster_id=? WHERE claim_id=?");
                try { ps.setLong(1, adjusterId); ps.setLong(2, claimId); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "CLAIM", String.valueOf(claimId), "ASSIGN", "OK", "adjuster " + adjusterId);
                return null;
            }
        });
    }

    public void setReserve(final String token, final long claimId, final long reserve) {
        if (reserve < 0) { throw new ValidationException("Reserve cannot be negative"); }
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                ClaimStatus st = lock(c, claimId);
                if (!st.isWorkable()) { throw new ValidationException("Claim is already finalised"); }
                PreparedStatement ps = c.prepareStatement("UPDATE pins_claim SET reserve_amt=?, status=? WHERE claim_id=?");
                try { ps.setLong(1, reserve); ps.setString(2, st == ClaimStatus.OPEN ? ClaimStatus.INVESTIGATE.name() : st.name()); ps.setLong(3, claimId); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "CLAIM", String.valueOf(claimId), "RESERVE", "OK", String.valueOf(reserve));
                return null;
            }
        });
    }

    /** Pays from the reserve. Payment row, reserve and paid totals, ledger journal and audit commit together. */
    public long pay(final String token, final long claimId, final long amount) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_PAY");
                PreparedStatement ps = c.prepareStatement("SELECT reserve_amt,status FROM pins_claim WHERE claim_id=? FOR UPDATE");
                long reserve;
                try {
                    ps.setLong(1, claimId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Claim not found"); }
                    ClaimStatus st = ClaimStatus.valueOf(rs.getString(2));
                    if (!st.isPayable()) { throw new ValidationException("Claim is not payable in status " + st); }
                    reserve = rs.getLong(1);
                } finally { ps.close(); }
                long limit = auth.cfgInt(c, "claim.pay.approval.limit", 2500000);
                Validators.checkClaimPayment(amount, reserve, limit, isAdmin(c, uid));
                long id = Db.nextId(c);
                PreparedStatement ins = c.prepareStatement("INSERT INTO pins_claim_payment(payment_id,claim_id,amount,paid_by) VALUES (?,?,?,?)");
                try { ins.setLong(1, id); ins.setLong(2, claimId); ins.setLong(3, amount); ins.setLong(4, uid); ins.executeUpdate(); } finally { ins.close(); }
                PreparedStatement up = c.prepareStatement("UPDATE pins_claim SET reserve_amt=reserve_amt-?, paid_amt=paid_amt+? WHERE claim_id=?");
                try { up.setLong(1, amount); up.setLong(2, amount); up.setLong(3, claimId); up.executeUpdate(); } finally { up.close(); }
                LedgerService.post(c, "CLAIM_PAYMENT", id, "claim " + claimId + " payment", LedgerRules.pair(LedgerRules.CLAIMS_PAID, LedgerRules.CASH, amount));
                AuditService.record(c, uid, "CLAIM", String.valueOf(claimId), "PAYMENT", "OK", String.valueOf(amount));
                return id;
            }
        });
    }

    private boolean isAdmin(Connection c, long uid) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM pins_user WHERE user_id=? AND role_code='ADMIN'");
        try { ps.setLong(1, uid); ResultSet rs = ps.executeQuery(); rs.next(); return rs.getInt(1) == 1; } finally { ps.close(); }
    }

    public void settle(final String token, final long claimId) { finalise(token, claimId, ClaimStatus.SETTLED); }
    public void deny(final String token, final long claimId) { finalise(token, claimId, ClaimStatus.DENIED); }
    public void close(final String token, final long claimId) { finalise(token, claimId, ClaimStatus.CLOSED); }

    private void finalise(final String token, final long claimId, final ClaimStatus to) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                lock(c, claimId).requireTransition(to);
                boolean clearReserve = to == ClaimStatus.CLOSED || to == ClaimStatus.DENIED;
                PreparedStatement ps = c.prepareStatement("UPDATE pins_claim SET status=?, reserve_amt=CASE WHEN ?='Y' THEN 0 ELSE reserve_amt END WHERE claim_id=?");
                try { ps.setString(1, to.name()); ps.setString(2, clearReserve ? "Y" : "N"); ps.setLong(3, claimId); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "CLAIM", String.valueOf(claimId), to.name(), "OK", null);
                return null;
            }
        });
    }

    public void flagFraud(final String token, final long claimId, final boolean flag) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CLAIM_WRITE");
                PreparedStatement ps = c.prepareStatement("UPDATE pins_claim SET fraud_flag=? WHERE claim_id=?");
                try { ps.setString(1, flag ? "Y" : "N"); ps.setLong(2, claimId); if (ps.executeUpdate() != 1) { throw new ValidationException("Claim not found"); } } finally { ps.close(); }
                AuditService.record(c, uid, "CLAIM", String.valueOf(claimId), "FRAUD_FLAG", flag ? "SET" : "CLEARED", null);
                return null;
            }
        });
    }

    /** One claim: {id, claim no, policy id, status, reserve, paid, fraud flag}. */
    public String[] find(final String token, final long claimId) {
        return db.inTx(new Db.Work<String[]>() {
            public String[] run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT claim_id,claim_no,policy_id,status,reserve_amt,paid_amt,fraud_flag FROM pins_claim WHERE claim_id=?");
                try {
                    ps.setLong(1, claimId); ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Claim not found"); }
                    String[] row = new String[7]; for (int i = 0; i < 7; i++) { row[i] = rs.getString(i + 1); }
                    return row;
                } finally { ps.close(); }
            }
        });
    }

    /** Service-level query used by tests and batch callers; the web UI reads through ClaimSearchVO. */
    public List<String[]> search(final String token, final String status, final boolean fraudOnly) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                int max = auth.cfgInt(c, "search.max.rows", 200);
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT claim_id,claim_no,policy_id,status,reserve_amt,paid_amt,fraud_flag FROM pins_claim "
                    + "WHERE (? IS NULL OR status=?) AND (?='N' OR fraud_flag='Y') ORDER BY claim_id) WHERE ROWNUM <= ?");
                try {
                    String s = status == null || status.length() == 0 ? null : status;
                    ps.setString(1, s); ps.setString(2, s); ps.setString(3, fraudOnly ? "Y" : "N"); ps.setInt(4, max);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { String[] row = new String[7]; for (int i = 0; i < 7; i++) { row[i] = rs.getString(i + 1); } out.add(row); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
