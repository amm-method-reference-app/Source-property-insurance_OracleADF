package com.example.pins.svc;

import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;

public class ReportService {
    private final Db db; private final AuthService auth;
    public ReportService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    private static String sqlFor(String report) {
        if ("POLICIES".equals(report)) { return "SELECT policy_no,status,sum_insured,premium,TO_CHAR(expiry_date,'YYYY-MM-DD') expiry FROM pins_policy WHERE (? IS NULL OR status=?) ORDER BY policy_id"; }
        if ("CLAIMS".equals(report)) { return "SELECT claim_no,status,reserve_amt,paid_amt,fraud_flag FROM pins_claim WHERE (? IS NULL OR status=?) ORDER BY claim_id"; }
        if ("BILLING".equals(report)) { return "SELECT invoice_id,policy_id,amount_due,amount_paid,status FROM pins_invoice WHERE (? IS NULL OR status=?) ORDER BY invoice_id"; }
        if ("JOBS".equals(report)) { return "SELECT job_name,status,rows_affected,message FROM pins_job_run WHERE (? IS NULL OR status=?) ORDER BY run_id"; }
        throw new ValidationException("Unknown report " + report);
    }

    /** Returns CSV text with a generated-at line; an empty result still returns headers plus a note. */
    public String csv(final String token, final String report, final String statusFilter) {
        final String sql = sqlFor(report);
        return db.inTx(new Db.Work<String>() {
            public String run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "REPORT");
                int max = auth.cfgInt(c, "search.max.rows", 200) * 25;
                PreparedStatement ps = c.prepareStatement(sql);
                try {
                    String f = statusFilter == null || statusFilter.length() == 0 ? null : statusFilter;
                    ps.setString(1, f); ps.setString(2, f); ps.setMaxRows(max);
                    ResultSet rs = ps.executeQuery();
                    ResultSetMetaData md = rs.getMetaData();
                    StringBuilder sb = new StringBuilder("# Report " + report + " generated " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + "\r\n");
                    for (int i = 1; i <= md.getColumnCount(); i++) { sb.append(i > 1 ? "," : "").append(Validators.csv(md.getColumnLabel(i))); }
                    sb.append("\r\n");
                    int rows = 0;
                    while (rs.next()) {
                        for (int i = 1; i <= md.getColumnCount(); i++) { sb.append(i > 1 ? "," : "").append(Validators.csv(rs.getString(i))); }
                        sb.append("\r\n"); rows++;
                    }
                    if (rows == 0) { sb.append("# no rows match the filter\r\n"); }
                    AuditService.record(c, uid, "REPORT", report, "EXPORT", "OK", rows + " rows");
                    return sb.toString();
                } finally { ps.close(); }
            }
        });
    }
}
