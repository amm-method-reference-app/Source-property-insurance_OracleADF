package com.example.pins.svc;

import com.example.pins.rules.LedgerRules;
import com.example.pins.rules.ValidationException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Double-entry ledger. {@link #post} is called inside the business transaction so money and ledger commit together. */
public class LedgerService {
    private final Db db; private final AuthService auth;
    public LedgerService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    /** Writes one balanced journal. Returns the journal id. Rolls back with the caller's transaction on failure. */
    public static long post(Connection c, String refType, long refId, String memo, LedgerRules.Line[] lines) throws SQLException {
        LedgerRules.requireBalanced(lines);
        long journal = Db.nextId(c);
        for (LedgerRules.Line l : lines) {
            PreparedStatement ps = c.prepareStatement("INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (?,?,?,?,?,?,?,?)");
            try {
                ps.setLong(1, Db.nextId(c)); ps.setLong(2, journal); ps.setString(3, l.account); ps.setLong(4, l.debit); ps.setLong(5, l.credit);
                ps.setString(6, refType); ps.setLong(7, refId); ps.setString(8, memo);
                ps.executeUpdate();
            } finally { ps.close(); }
        }
        return journal;
    }

    /** Account totals: {account, debits, credits, natural balance}. */
    public List<String[]> trialBalance(final String token) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "LEDGER_VIEW");
                PreparedStatement ps = c.prepareStatement("SELECT account,SUM(debit),SUM(credit) FROM pins_ledger GROUP BY account ORDER BY account");
                try {
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) {
                        long d = rs.getLong(2), cr = rs.getLong(3);
                        out.add(new String[] {rs.getString(1), String.valueOf(d), String.valueOf(cr), String.valueOf(LedgerRules.naturalBalance(rs.getString(1), d, cr))});
                    }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    /** Number of journals whose debits differ from credits (should be 0). */
    public int countUnbalancedJournals(final String token) {
        return db.inTx(new Db.Work<Integer>() {
            public Integer run(Connection c) throws SQLException {
                auth.require(c, token, "LEDGER_VIEW");
                return unbalanced(c);
            }
        });
    }

    static int unbalanced(Connection c) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM (SELECT journal_id FROM pins_ledger GROUP BY journal_id HAVING SUM(debit) <> SUM(credit))");
        try { ResultSet rs = ps.executeQuery(); rs.next(); return rs.getInt(1); } finally { ps.close(); }
    }

    /** Overall ledger check used by the LEDGER_CHECK job: total debits must equal total credits. */
    static boolean totalsBalanced(Connection c) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT NVL(SUM(debit),0), NVL(SUM(credit),0) FROM pins_ledger");
        try { ResultSet rs = ps.executeQuery(); rs.next(); return rs.getLong(1) == rs.getLong(2); } finally { ps.close(); }
    }

    public List<String[]> entriesFor(final String token, final String refType, final long refId) {
        if (refType == null || refType.trim().length() == 0) { throw new ValidationException("Reference type is required"); }
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "LEDGER_VIEW");
                PreparedStatement ps = c.prepareStatement("SELECT journal_id,account,debit,credit,memo FROM pins_ledger WHERE ref_type=? AND ref_id=? ORDER BY entry_id");
                try {
                    ps.setString(1, refType); ps.setLong(2, refId);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
