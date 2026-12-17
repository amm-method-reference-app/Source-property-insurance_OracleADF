package com.example.pins.svc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class AuditService {
    private final Db db; private final AuthService auth;
    public AuditService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    /** Writes inside the caller's transaction so the audit row commits or rolls back with the business change. */
    public static void record(Connection c, Long userId, String entity, String entityId, String action, String outcome, String detail) throws SQLException {
        PreparedStatement ps = c.prepareStatement("INSERT INTO pins_audit(audit_id,user_id,entity,entity_id,action,outcome,detail) VALUES (?,?,?,?,?,?,?)");
        try {
            ps.setLong(1, Db.nextId(c));
            if (userId == null) { ps.setNull(2, java.sql.Types.NUMERIC); } else { ps.setLong(2, userId.longValue()); }
            ps.setString(3, entity); ps.setString(4, entityId); ps.setString(5, action); ps.setString(6, outcome);
            ps.setString(7, detail == null ? null : (detail.length() > 300 ? detail.substring(0, 300) : detail));
            ps.executeUpdate();
        } finally { ps.close(); }
    }

    /** Records a denial or failure in its own transaction (the business transaction has already rolled back). */
    public void recordSeparate(Long userId, String entity, String entityId, String action, String outcome, String detail) {
        final Long u = userId; final String e = entity, i = entityId, a = action, o = outcome, d = detail;
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException { record(c, u, e, i, a, o, d); return null; }
        });
    }

    public List<String[]> search(final String token, final String entity, final String outcome, final int max) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "AUDIT_VIEW");
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT audit_id,entity,entity_id,action,outcome,detail,TO_CHAR(at_ts,'YYYY-MM-DD HH24:MI:SS') FROM pins_audit "
                    + "WHERE (? IS NULL OR entity=?) AND (? IS NULL OR outcome=?) ORDER BY audit_id DESC) WHERE ROWNUM <= ?");
                try {
                    ps.setString(1, entity); ps.setString(2, entity); ps.setString(3, outcome); ps.setString(4, outcome); ps.setInt(5, max);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) {
                        String[] row = new String[7];
                        for (int k = 0; k < 7; k++) { row[k] = rs.getString(k + 1); }
                        out.add(row);
                    }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
