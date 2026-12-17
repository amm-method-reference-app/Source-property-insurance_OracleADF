package com.example.pins.svc;

import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.PasswordHasher;
import com.example.pins.rules.ValidationException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;

/** Login, sessions, lockout and permission checks. Every protected service calls {@link #require}. */
public class AuthService {
    public static final class Session {
        public final String token; public final long userId; public final String username; public final String role;
        Session(String t, long u, String n, String r) { token = t; userId = u; username = n; role = r; }
    }

    private final Db db;
    private final SecureRandom rnd = new SecureRandom();
    public AuthService(Db db) { this.db = db; }

    public int cfgInt(Connection c, String key, int def) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT cfg_value FROM pins_config WHERE cfg_key=?");
        try { ps.setString(1, key); ResultSet rs = ps.executeQuery(); return rs.next() ? Integer.parseInt(rs.getString(1)) : def; } finally { ps.close(); }
    }

    public Session login(final String username, final char[] password) {
        final boolean[] failed = new boolean[1];
        Session s = db.inTx(new Db.Work<Session>() {
            public Session run(Connection c) throws SQLException {
                PreparedStatement ps = c.prepareStatement("SELECT user_id,role_code,pw_salt,pw_hash,pw_iterations,failed_logins,locked_until,active_flag FROM pins_user WHERE username=? FOR UPDATE");
                try {
                    ps.setString(1, username);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { AuditService.record(c, null, "USER", username, "LOGIN", "DENIED", "unknown user"); failed[0] = true; return null; }
                    long uid = rs.getLong(1); String role = rs.getString(2);
                    Timestamp locked = rs.getTimestamp(7);
                    if ("N".equals(rs.getString(8)) || (locked != null && locked.after(new Timestamp(System.currentTimeMillis())))) {
                        AuditService.record(c, uid, "USER", username, "LOGIN", "DENIED", "locked or inactive"); failed[0] = true; return null;
                    }
                    boolean ok = PasswordHasher.verify(password, rs.getString(3), rs.getInt(5), rs.getString(4));
                    if (!ok) {
                        int maxFail = cfgInt(c, "lockout.max.failures", 5), mins = cfgInt(c, "lockout.minutes", 15);
                        int n = rs.getInt(6) + 1;
                        PreparedStatement up = c.prepareStatement("UPDATE pins_user SET failed_logins=?, locked_until=? WHERE user_id=?");
                        try {
                            up.setInt(1, n >= maxFail ? 0 : n);
                            if (n >= maxFail) { up.setTimestamp(2, new Timestamp(System.currentTimeMillis() + mins * 60000L)); } else { up.setNull(2, java.sql.Types.TIMESTAMP); }
                            up.setLong(3, uid); up.executeUpdate();
                        } finally { up.close(); }
                        AuditService.record(c, uid, "USER", username, "LOGIN", "DENIED", n >= maxFail ? "bad password; account locked" : "bad password");
                        failed[0] = true; return null;
                    }
                    PreparedStatement reset = c.prepareStatement("UPDATE pins_user SET failed_logins=0, locked_until=NULL WHERE user_id=?");
                    try { reset.setLong(1, uid); reset.executeUpdate(); } finally { reset.close(); }
                    byte[] raw = new byte[24]; rnd.nextBytes(raw);
                    StringBuilder tok = new StringBuilder(); for (byte b : raw) { tok.append(String.format("%02x", b & 0xff)); }
                    PreparedStatement ins = c.prepareStatement("INSERT INTO pins_session(token,user_id,created_at,last_seen) VALUES (?,?,SYSTIMESTAMP,SYSTIMESTAMP)");
                    try { ins.setString(1, tok.toString()); ins.setLong(2, uid); ins.executeUpdate(); } finally { ins.close(); }
                    AuditService.record(c, uid, "USER", username, "LOGIN", "OK", null);
                    return new Session(tok.toString(), uid, username, role);
                } finally { ps.close(); }
            }
        });
        if (s == null) { throw new AccessDeniedException("Login failed"); }
        return s;
    }

    public void logout(final String token) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                PreparedStatement ps = c.prepareStatement("UPDATE pins_session SET ended_at=SYSTIMESTAMP WHERE token=? AND ended_at IS NULL");
                try { ps.setString(1, token); ps.executeUpdate(); } finally { ps.close(); }
                return null;
            }
        });
    }

    /** Validates the session (expiry, logout) inside the caller's transaction and checks the permission. Returns user id. */
    public long require(Connection c, String token, String permission) throws SQLException {
        if (token == null) { throw new AccessDeniedException("Not signed in"); }
        int timeout = cfgInt(c, "session.timeout.minutes", 30);
        PreparedStatement ps = c.prepareStatement("SELECT s.user_id, u.role_code, (SYSTIMESTAMP - s.last_seen) FROM pins_session s JOIN pins_user u ON u.user_id=s.user_id "
            + "WHERE s.token=? AND s.ended_at IS NULL AND u.active_flag='Y' AND s.last_seen > SYSTIMESTAMP - NUMTODSINTERVAL(?, 'MINUTE')");
        long uid; String role;
        try {
            ps.setString(1, token); ps.setInt(2, timeout);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) { throw new AccessDeniedException("Session expired or invalid"); }
            uid = rs.getLong(1); role = rs.getString(2);
        } finally { ps.close(); }
        PreparedStatement pp = c.prepareStatement("SELECT COUNT(*) FROM pins_permission WHERE role_code=? AND permission=?");
        try {
            pp.setString(1, role); pp.setString(2, permission);
            ResultSet rs = pp.executeQuery(); rs.next();
            if (rs.getInt(1) == 0) { throw new AccessDeniedException("Role " + role + " lacks permission " + permission); }
        } finally { pp.close(); }
        PreparedStatement touch = c.prepareStatement("UPDATE pins_session SET last_seen=SYSTIMESTAMP WHERE token=?");
        try { touch.setString(1, token); touch.executeUpdate(); } finally { touch.close(); }
        return uid;
    }

    /** Authorizes a token for a permission in its own transaction; returns the user id. Used by the application module before it opens a view object. */
    public long check(final String token, final String permission) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException { return require(c, token, permission); }
        });
    }

    /** Configured row limit for searches. */
    public int searchLimit() {
        return db.inTx(new Db.Work<Integer>() {
            public Integer run(Connection c) throws SQLException { return cfgInt(c, "search.max.rows", 200); }
        });
    }

    public void changePassword(final String token, final char[] oldPw, final char[] newPw) {
        PasswordHasher.requireStrong(newPw);
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                PreparedStatement ps = c.prepareStatement("SELECT u.user_id,u.pw_salt,u.pw_hash,u.pw_iterations FROM pins_user u JOIN pins_session s ON s.user_id=u.user_id WHERE s.token=? AND s.ended_at IS NULL FOR UPDATE OF u.pw_hash");
                try {
                    ps.setString(1, token);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new AccessDeniedException("Session expired or invalid"); }
                    if (!PasswordHasher.verify(oldPw, rs.getString(2), rs.getInt(4), rs.getString(3))) { throw new ValidationException("Current password is incorrect"); }
                    setPassword(c, rs.getLong(1), newPw);
                    AuditService.record(c, rs.getLong(1), "USER", String.valueOf(rs.getLong(1)), "PASSWORD_CHANGE", "OK", null);
                } finally { ps.close(); }
                return null;
            }
        });
    }

    /** Admin reset: caller must hold ADMIN permission. */
    public void resetPassword(final String token, final long targetUser, final char[] newPw) {
        PasswordHasher.requireStrong(newPw);
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long admin = require(c, token, "ADMIN");
                setPassword(c, targetUser, newPw);
                AuditService.record(c, admin, "USER", String.valueOf(targetUser), "PASSWORD_RESET", "OK", null);
                return null;
            }
        });
    }

    public static void setPassword(Connection c, long userId, char[] pw) throws SQLException {
        String salt = PasswordHasher.newSalt();
        PreparedStatement ps = c.prepareStatement("UPDATE pins_user SET pw_salt=?, pw_hash=?, pw_iterations=?, failed_logins=0, locked_until=NULL WHERE user_id=?");
        try {
            ps.setString(1, salt); ps.setString(2, PasswordHasher.hash(pw, salt, PasswordHasher.DEFAULT_ITERATIONS));
            ps.setInt(3, PasswordHasher.DEFAULT_ITERATIONS); ps.setLong(4, userId); ps.executeUpdate();
        } finally { ps.close(); }
    }
}

