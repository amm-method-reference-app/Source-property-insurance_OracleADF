package com.example.pins.svc;

import com.example.pins.rules.PolicyStatus;
import com.example.pins.rules.RatingEngine;
import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class PolicyService {
    private final Db db; private final AuthService auth;
    public PolicyService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    private long cfgLong(Connection c, String key, long def) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT cfg_value FROM pins_config WHERE cfg_key=?");
        try { ps.setString(1, key); ResultSet rs = ps.executeQuery(); return rs.next() ? Long.parseLong(rs.getString(1)) : def; } finally { ps.close(); }
    }

    /** Creates a QUOTE (or REFERRED when rules require underwriting review) with a computed premium. */
    public long quote(final String token, final long propertyId, final long sumInsured, final long deductible, final java.util.Date effective) {
        if (effective == null) { throw new ValidationException("Effective date is required"); }
        final Calendar cal = Calendar.getInstance(); cal.setTime(effective); cal.add(Calendar.YEAR, 1);
        final java.util.Date expiry = cal.getTime();
        Validators.requireDateOrder(effective, expiry);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_QUOTE");
                PreparedStatement ps = c.prepareStatement("SELECT customer_id,year_built,construction,flood_zone,replacement_value,region_code FROM pins_property WHERE property_id=?");
                long cust; int yb; String cons; boolean flood; long rv; String region;
                try {
                    ps.setLong(1, propertyId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Property not found"); }
                    cust = rs.getLong(1); yb = rs.getInt(2); cons = rs.getString(3); flood = "Y".equals(rs.getString(4)); rv = rs.getLong(5); region = rs.getString(6);
                } finally { ps.close(); }
                PreparedStatement mo = c.prepareStatement("SELECT COUNT(*) FROM pins_moratorium WHERE region_code=? AND ? BETWEEN start_date AND end_date");
                try {
                    mo.setString(1, region); mo.setDate(2, new Date(effective.getTime()));
                    ResultSet mr = mo.executeQuery(); mr.next();
                    if (mr.getInt(1) > 0) { throw new ValidationException("New business is suspended in region " + region + " on the effective date (moratorium)"); }
                } finally { mo.close(); }
                if (sumInsured > rv * 120 / 100) { throw new ValidationException("Sum insured exceeds 120% of replacement value"); }
                RatingEngine.Result r = RatingEngine.rate(sumInsured, deductible, cons, yb, Calendar.getInstance().get(Calendar.YEAR), flood, cfgLong(c, "uw.referral.sum.insured", 50000000L));
                long id = Db.nextId(c);
                PreparedStatement ins = c.prepareStatement("INSERT INTO pins_policy(policy_id,policy_no,customer_id,property_id,status,sum_insured,deductible,premium,effective_date,expiry_date) VALUES (?,?,?,?,?,?,?,?,?,?)");
                try {
                    ins.setLong(1, id); ins.setString(2, "POL" + String.format("%07d", id % 10000000)); ins.setLong(3, cust); ins.setLong(4, propertyId);
                    ins.setString(5, r.referral ? "REFERRED" : "QUOTE"); ins.setLong(6, sumInsured); ins.setLong(7, deductible); ins.setLong(8, r.premium);
                    ins.setDate(9, new Date(effective.getTime())); ins.setDate(10, new Date(expiry.getTime()));
                    ins.executeUpdate();
                } finally { ins.close(); }
                event(c, id, "QUOTED", r.referral ? r.referralReason : "quote issued");
                AuditService.record(c, uid, "POLICY", String.valueOf(id), "QUOTE", "OK", r.referral ? "referred: " + r.referralReason : null);
                if (r.referral) {
                    createTask(c, "Underwriting referral for policy " + id, id);
                    PreparedStatement un = c.prepareStatement("INSERT INTO pins_notification(notif_id,user_id,message) SELECT pins_seq.NEXTVAL,user_id,? FROM pins_user WHERE role_code='UNDERWRITER' AND active_flag='Y'");
                    try { un.setString(1, "Policy " + id + " needs underwriting review"); un.executeUpdate(); } finally { un.close(); }
                }
                return id;
            }
        });
    }

    static void event(Connection c, long policyId, String type, String detail) throws SQLException {
        PreparedStatement ps = c.prepareStatement("INSERT INTO pins_policy_event(event_id,policy_id,event_type,detail) VALUES (?,?,?,?)");
        try { ps.setLong(1, Db.nextId(c)); ps.setLong(2, policyId); ps.setString(3, type); ps.setString(4, detail); ps.executeUpdate(); } finally { ps.close(); }
    }

    static void createTask(Connection c, String title, long policyId) throws SQLException {
        PreparedStatement ps = c.prepareStatement("INSERT INTO pins_task(task_id,title,related_policy,due_date) VALUES (?,?,?,TRUNC(SYSDATE)+3)");
        try { ps.setLong(1, Db.nextId(c)); ps.setString(2, title); ps.setLong(3, policyId); ps.executeUpdate(); } finally { ps.close(); }
    }

    private PolicyStatus lockStatus(Connection c, long policyId) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT status FROM pins_policy WHERE policy_id=? FOR UPDATE");
        try {
            ps.setLong(1, policyId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) { throw new ValidationException("Policy not found"); }
            return PolicyStatus.valueOf(rs.getString(1));
        } finally { ps.close(); }
    }

    private void setStatus(Connection c, long policyId, PolicyStatus from, PolicyStatus to, String eventType, String detail) throws SQLException {
        from.requireTransition(to);
        PreparedStatement ps = c.prepareStatement("UPDATE pins_policy SET status=?, version_no=version_no+1 WHERE policy_id=? AND status=?");
        try {
            ps.setString(1, to.name()); ps.setLong(2, policyId); ps.setString(3, from.name());
            if (ps.executeUpdate() != 1) { throw new ValidationException("Policy changed concurrently; retry"); }
        } finally { ps.close(); }
        event(c, policyId, eventType, detail);
    }

    /** Binds a quote and issues the first invoice atomically with the audit row. */
    public void bind(final String token, final long policyId) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_BIND");
                PolicyStatus st = lockStatus(c, policyId);
                setStatus(c, policyId, st, PolicyStatus.BOUND, "BOUND", "bound by user " + uid);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_invoice(invoice_id,policy_id,amount_due,due_date,status) SELECT ?,policy_id,premium,TRUNC(SYSDATE)+30,'OPEN' FROM pins_policy WHERE policy_id=? AND premium>0");
                try { ps.setLong(1, Db.nextId(c)); ps.setLong(2, policyId); ps.executeUpdate(); } finally { ps.close(); }
                PreparedStatement bill = c.prepareStatement("SELECT invoice_id,amount_due FROM pins_invoice WHERE policy_id=? ORDER BY invoice_id DESC");
                try {
                    bill.setLong(1, policyId); ResultSet br = bill.executeQuery();
                    if (br.next()) { LedgerService.post(c, "INVOICE", br.getLong(1), "premium billed", com.example.pins.rules.LedgerRules.pair(com.example.pins.rules.LedgerRules.RECEIVABLE, com.example.pins.rules.LedgerRules.REVENUE, br.getLong(2))); }
                } finally { bill.close(); }
                AuditService.record(c, uid, "POLICY", String.valueOf(policyId), "BIND", "OK", null);
                return null;
            }
        });
    }

    /** Underwriter decision on a REFERRED policy: approve returns it to QUOTE (ready to bind); decline cancels it. */
    public void decideReferral(final String token, final long policyId, final boolean approve, final String note) {
        final String n = Validators.requireText(note, "Decision note", 200);
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "UW_DECIDE");
                PolicyStatus st = lockStatus(c, policyId);
                if (st != PolicyStatus.REFERRED) { throw new ValidationException("Policy is not in referral"); }
                setStatus(c, policyId, st, approve ? PolicyStatus.QUOTE : PolicyStatus.CANCELLED, approve ? "UW_APPROVED" : "UW_DECLINED", n);
                AuditService.record(c, uid, "POLICY", String.valueOf(policyId), "UW_DECISION", approve ? "APPROVED" : "DECLINED", n);
                return null;
            }
        });
    }

    public void activate(final String token, final long policyId) {
        transition(token, policyId, PolicyStatus.ACTIVE, "ACTIVATED", "POLICY_BIND", "inception");
    }

    public void cancel(final String token, final long policyId, final String reason) {
        transition(token, policyId, PolicyStatus.CANCELLED, "CANCELLED", "POLICY_ADMIN", Validators.requireText(reason, "Reason", 200));
    }

    public void reinstate(final String token, final long policyId, final String reason) {
        transition(token, policyId, PolicyStatus.ACTIVE, "REINSTATED", "POLICY_ADMIN", Validators.requireText(reason, "Reason", 200));
    }

    private void transition(final String token, final long policyId, final PolicyStatus to, final String evt, final String permission, final String detail) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, permission);
                PolicyStatus st = lockStatus(c, policyId);
                setStatus(c, policyId, st, to, evt, detail);
                AuditService.record(c, uid, "POLICY", String.valueOf(policyId), evt, "OK", detail);
                return null;
            }
        });
    }

    /** Endorsement: changes the sum insured of an ACTIVE policy and re-rates the premium. */
    public void endorse(final String token, final long policyId, final long newSumInsured) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_ADMIN");
                PreparedStatement ps = c.prepareStatement("SELECT p.status,p.deductible,r.construction,r.year_built,r.flood_zone,r.replacement_value FROM pins_policy p JOIN pins_property r ON r.property_id=p.property_id WHERE p.policy_id=? FOR UPDATE OF p.status");
                long ded; String cons; int yb; boolean flood; long rv;
                try {
                    ps.setLong(1, policyId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy not found"); }
                    if (!"ACTIVE".equals(rs.getString(1))) { throw new ValidationException("Only ACTIVE policies can be endorsed"); }
                    ded = rs.getLong(2); cons = rs.getString(3); yb = rs.getInt(4); flood = "Y".equals(rs.getString(5)); rv = rs.getLong(6);
                } finally { ps.close(); }
                if (newSumInsured > rv * 120 / 100) { throw new ValidationException("Sum insured exceeds 120% of replacement value"); }
                RatingEngine.Result r = RatingEngine.rate(newSumInsured, ded, cons, yb, Calendar.getInstance().get(Calendar.YEAR), flood, Long.MAX_VALUE);
                PreparedStatement up = c.prepareStatement("UPDATE pins_policy SET sum_insured=?, premium=?, version_no=version_no+1 WHERE policy_id=?");
                try { up.setLong(1, newSumInsured); up.setLong(2, r.premium); up.setLong(3, policyId); up.executeUpdate(); } finally { up.close(); }
                event(c, policyId, "ENDORSED", "sum insured " + newSumInsured);
                AuditService.record(c, uid, "POLICY", String.valueOf(policyId), "ENDORSE", "OK", "new premium " + r.premium);
                return null;
            }
        });
    }

    /** Renewal: creates a new QUOTE for the following term from an ACTIVE or EXPIRED policy. */
    public long renew(final String token, final long policyId) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_QUOTE");
                PreparedStatement ps = c.prepareStatement("SELECT customer_id,property_id,status,sum_insured,deductible,premium,expiry_date FROM pins_policy WHERE policy_id=?");
                try {
                    ps.setLong(1, policyId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy not found"); }
                    String st = rs.getString(3);
                    if (!"ACTIVE".equals(st) && !"EXPIRED".equals(st)) { throw new ValidationException("Only ACTIVE or EXPIRED policies can be renewed"); }
                    long id = Db.nextId(c);
                    PreparedStatement ins = c.prepareStatement("INSERT INTO pins_policy(policy_id,policy_no,customer_id,property_id,status,sum_insured,deductible,premium,effective_date,expiry_date) VALUES (?,?,?,?,'QUOTE',?,?,?,?,ADD_MONTHS(?,12))");
                    try {
                        ins.setLong(1, id); ins.setString(2, "POL" + String.format("%07d", id % 10000000)); ins.setLong(3, rs.getLong(1)); ins.setLong(4, rs.getLong(2));
                        ins.setLong(5, rs.getLong(4)); ins.setLong(6, rs.getLong(5)); ins.setLong(7, rs.getLong(6));
                        ins.setDate(8, rs.getDate(7)); ins.setDate(9, rs.getDate(7));
                        ins.executeUpdate();
                    } finally { ins.close(); }
                    event(c, id, "RENEWAL_QUOTE", "renews policy " + policyId);
                    AuditService.record(c, uid, "POLICY", String.valueOf(id), "RENEW", "OK", "from " + policyId);
                    return id;
                } finally { ps.close(); }
            }
        });
    }

    /** One policy: {id, policy no, status, sum insured, premium, version}. */
    public String[] find(final String token, final long policyId) {
        return db.inTx(new Db.Work<String[]>() {
            public String[] run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT policy_id,policy_no,status,sum_insured,premium,version_no FROM pins_policy WHERE policy_id=?");
                try {
                    ps.setLong(1, policyId); ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy not found"); }
                    String[] row = new String[6]; for (int i = 0; i < 6; i++) { row[i] = rs.getString(i + 1); }
                    return row;
                } finally { ps.close(); }
            }
        });
    }

    public List<String[]> search(final String token, final String status, final String text) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                int max = auth.cfgInt(c, "search.max.rows", 200);
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT p.policy_id,p.policy_no,u.full_name,p.status,p.sum_insured,p.premium,TO_CHAR(p.expiry_date,'YYYY-MM-DD') "
                    + "FROM pins_policy p JOIN pins_customer u ON u.customer_id=p.customer_id WHERE (? IS NULL OR p.status=?) AND (? IS NULL OR p.policy_no=? OR UPPER(u.full_name) LIKE ?) "
                    + "ORDER BY p.policy_id) WHERE ROWNUM <= ?");
                try {
                    String s = status == null || status.length() == 0 ? null : status;
                    String t = text == null || text.trim().length() == 0 ? null : text.trim();
                    ps.setString(1, s); ps.setString(2, s); ps.setString(3, t); ps.setString(4, t);
                    ps.setString(5, t == null ? null : "%" + t.toUpperCase().replace("%", "") + "%"); ps.setInt(6, max);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { String[] row = new String[7]; for (int i = 0; i < 7; i++) { row[i] = rs.getString(i + 1); } out.add(row); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
