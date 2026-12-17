package com.example.pins.svc;

import com.example.pins.rules.FinanceRules;
import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Users/roles/lookups, correspondence, notifications, moratoria, dashboard. */
public class AdminService {
    private final Db db; private final AuthService auth;
    public AdminService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    private List<String[]> rows(final String token, final String perm, final String sql, final long arg, final boolean hasArg, final int cols) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, perm);
                PreparedStatement ps = c.prepareStatement(sql);
                try {
                    if (hasArg) { ps.setLong(1, arg); }
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { String[] r = new String[cols]; for (int i = 0; i < cols; i++) { r[i] = rs.getString(i + 1); } out.add(r); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    public List<String[]> users(String token) { return rows(token, "ADMIN", "SELECT user_id,username,role_code,active_flag,failed_logins FROM pins_user ORDER BY user_id", 0, false, 5); }

    public long createUser(final String token, final String username, final String role) {
        final String u = Validators.requireText(username, "User name", 30);
        if (!u.matches("[a-z][a-z0-9_]{2,29}")) { throw new ValidationException("User name must be lower-case letters, digits or underscore, 3-30 characters"); }
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "ADMIN");
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_user(user_id,username,role_code) SELECT ?,?,role_code FROM pins_role WHERE role_code=?");
                try {
                    ps.setLong(1, id); ps.setString(2, u); ps.setString(3, role);
                    if (ps.executeUpdate() != 1) { throw new ValidationException("Unknown role " + role); }
                } catch (SQLException e) {
                    if (e.getErrorCode() == 1) { throw new ValidationException("User name already exists"); }
                    throw e;
                } finally { ps.close(); }
                AuditService.record(c, uid, "USER", String.valueOf(id), "CREATE", "OK", u + " as " + role);
                return id;
            }
        });
    }

    public void setUserActive(final String token, final long userId, final boolean active) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "ADMIN");
                if (uid == userId && !active) { throw new ValidationException("You cannot deactivate your own account"); }
                PreparedStatement ps = c.prepareStatement("UPDATE pins_user SET active_flag=? WHERE user_id=?");
                try { ps.setString(1, active ? "Y" : "N"); ps.setLong(2, userId); if (ps.executeUpdate() != 1) { throw new ValidationException("User not found"); } } finally { ps.close(); }
                AuditService.record(c, uid, "USER", String.valueOf(userId), active ? "ACTIVATE" : "DEACTIVATE", "OK", null);
                return null;
            }
        });
    }

    public List<String[]> rolePermissions(String token) { return rows(token, "ADMIN", "SELECT role_code,permission FROM pins_permission ORDER BY role_code,permission", 0, false, 2); }

    public void setConfig(final String token, final String key, final String value) {
        final String k = Validators.requireText(key, "Key", 40), v = Validators.requireText(value, "Value", 200);
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "ADMIN");
                PreparedStatement ps = c.prepareStatement("UPDATE pins_config SET cfg_value=? WHERE cfg_key=?");
                try { ps.setString(1, v); ps.setString(2, k); if (ps.executeUpdate() != 1) { throw new ValidationException("Unknown configuration key " + k); } } finally { ps.close(); }
                AuditService.record(c, uid, "CONFIG", k, "UPDATE", "OK", v);
                return null;
            }
        });
    }

    public List<String[]> config(String token) { return rows(token, "ADMIN", "SELECT cfg_key,cfg_value FROM pins_config ORDER BY cfg_key", 0, false, 2); }

    public long addMoratorium(final String token, final String region, final java.util.Date start, final java.util.Date end, final String reason) {
        final String rg = Validators.requireText(region, "Region", 4), why = Validators.requireText(reason, "Reason", 200);
        Validators.requireDateOrder(start, new java.util.Date(end == null ? 0 : end.getTime() + 1));
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "UW_ADMIN");
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_moratorium(moratorium_id,region_code,start_date,end_date,reason) VALUES (?,?,?,?,?)");
                try { ps.setLong(1, id); ps.setString(2, rg); ps.setDate(3, new java.sql.Date(start.getTime())); ps.setDate(4, new java.sql.Date(end.getTime())); ps.setString(5, why); ps.executeUpdate(); } finally { ps.close(); }
                AuditService.record(c, uid, "MORATORIUM", String.valueOf(id), "CREATE", "OK", rg);
                return id;
            }
        });
    }

    public List<String[]> moratoria(String token) { return rows(token, "UW_ADMIN", "SELECT moratorium_id,region_code,TO_CHAR(start_date,'YYYY-MM-DD'),TO_CHAR(end_date,'YYYY-MM-DD'),reason FROM pins_moratorium ORDER BY moratorium_id", 0, false, 5); }

    /** Renders a template for a policy and stores the correspondence. */
    public long generateLetter(final String token, final long policyId, final String templateCode) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_QUOTE");
                PreparedStatement t = c.prepareStatement("SELECT body FROM pins_template WHERE template_code=?");
                String body;
                try {
                    t.setString(1, templateCode); ResultSet rs = t.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Unknown template " + templateCode); }
                    body = rs.getString(1);
                } finally { t.close(); }
                PreparedStatement p = c.prepareStatement("SELECT u.full_name,p.policy_no,p.premium FROM pins_policy p JOIN pins_customer u ON u.customer_id=p.customer_id WHERE p.policy_id=?");
                Map<String, String> vals = new HashMap<String, String>();
                try {
                    p.setLong(1, policyId); ResultSet rs = p.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Policy not found"); }
                    vals.put("customer", rs.getString(1)); vals.put("policy_no", rs.getString(2)); vals.put("premium", com.example.pins.rules.Money.format(rs.getLong(3)));
                } finally { p.close(); }
                String text = FinanceRules.render(body, vals);
                long id = Db.nextId(c);
                PreparedStatement ins = c.prepareStatement("INSERT INTO pins_correspondence(corr_id,policy_id,template_code,rendered) VALUES (?,?,?,?)");
                try { ins.setLong(1, id); ins.setLong(2, policyId); ins.setString(3, templateCode); ins.setString(4, text); ins.executeUpdate(); } finally { ins.close(); }
                AuditService.record(c, uid, "CORRESPONDENCE", String.valueOf(id), "GENERATE", "OK", templateCode);
                return id;
            }
        });
    }

    public List<String[]> letters(String token, long policyId) { return rows(token, "CUSTOMER_READ", "SELECT corr_id,template_code,rendered FROM pins_correspondence WHERE policy_id=? ORDER BY corr_id", policyId, true, 3); }

    public void notify(final Connection c, final long userId, final String message) throws SQLException {
        PreparedStatement ps = c.prepareStatement("INSERT INTO pins_notification(notif_id,user_id,message) VALUES (?,?,?)");
        try { ps.setLong(1, Db.nextId(c)); ps.setLong(2, userId); ps.setString(3, message.length() > 300 ? message.substring(0, 300) : message); ps.executeUpdate(); } finally { ps.close(); }
    }

    /** Own unread notifications only. */
    public List<String[]> myNotifications(final String token) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT notif_id,message FROM pins_notification WHERE user_id=? AND read_flag='N' ORDER BY notif_id DESC");
                try {
                    ps.setLong(1, uid); ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    public void markRead(final String token, final long notifId) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("UPDATE pins_notification SET read_flag='Y' WHERE notif_id=? AND user_id=?");
                try { ps.setLong(1, notifId); ps.setLong(2, uid); if (ps.executeUpdate() != 1) { throw new ValidationException("Notification not found"); } } finally { ps.close(); }
                return null;
            }
        });
    }

    /** Dashboard figures for the signed-in user. */
    public String[] dashboard(final String token) {
        return db.inTx(new Db.Work<String[]>() {
            public String[] run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT (SELECT COUNT(*) FROM pins_policy WHERE status='ACTIVE'),(SELECT COUNT(*) FROM pins_policy WHERE status='REFERRED'),"
                    + "(SELECT COUNT(*) FROM pins_claim WHERE status IN ('OPEN','INVESTIGATE')),(SELECT COUNT(*) FROM pins_invoice WHERE status='OVERDUE'),(SELECT COUNT(*) FROM pins_task WHERE done_flag='N') FROM dual");
                try { ResultSet rs = ps.executeQuery(); rs.next(); return new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)}; } finally { ps.close(); }
            }
        });
    }
}
