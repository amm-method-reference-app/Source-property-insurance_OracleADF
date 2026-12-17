package com.example.pins.svc;

import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.io.ByteArrayInputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Synthetic document storage in a BLOB column with size/type/name limits, plus tasks. */
public class DocumentService {
    public static final int MAX_BYTES = 1024 * 1024;
    private final Db db; private final AuthService auth;
    public DocumentService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    public long upload(final String token, final long policyId, final String fileName, final String contentType, final byte[] data) {
        final String name = Validators.safeFileName(fileName);
        if (data == null || data.length == 0 || data.length > MAX_BYTES) { throw new ValidationException("File must be 1 byte to 1 MB"); }
        if (!"text/plain".equals(contentType) && !"application/pdf".equals(contentType)) { throw new ValidationException("Only text/plain and application/pdf are accepted"); }
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "POLICY_QUOTE");
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_document(doc_id,policy_id,file_name,content_type,content) VALUES (?,?,?,?,?)");
                try {
                    ps.setLong(1, id); ps.setLong(2, policyId); ps.setString(3, name); ps.setString(4, contentType);
                    ps.setBinaryStream(5, new ByteArrayInputStream(data), data.length); ps.executeUpdate();
                } finally { ps.close(); }
                AuditService.record(c, uid, "DOCUMENT", String.valueOf(id), "UPLOAD", "OK", name);
                return id;
            }
        });
    }

    public byte[] download(final String token, final long docId) {
        return db.inTx(new Db.Work<byte[]>() {
            public byte[] run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT content FROM pins_document WHERE doc_id=?");
                try {
                    ps.setLong(1, docId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Document not found"); }
                    return rs.getBytes(1);
                } finally { ps.close(); }
            }
        });
    }

    /** Document metadata for a policy: {id, file name, content type, size}. */
    public java.util.List<String[]> list(final String token, final long policyId) {
        return db.inTx(new Db.Work<java.util.List<String[]>>() {
            public java.util.List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT doc_id,file_name,content_type,DBMS_LOB.GETLENGTH(content) FROM pins_document WHERE policy_id=? ORDER BY doc_id");
                try {
                    ps.setLong(1, policyId); ResultSet rs = ps.executeQuery();
                    java.util.List<String[]> out = new java.util.ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    /** Returns {file name, content type} for a document; the bytes come from {@link #download}. */
    public String[] describe(final String token, final long docId) {
        return db.inTx(new Db.Work<String[]>() {
            public String[] run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT file_name,content_type FROM pins_document WHERE doc_id=?");
                try {
                    ps.setLong(1, docId); ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Document not found"); }
                    AuditService.record(c, uid, "DOCUMENT", String.valueOf(docId), "VIEW", "OK", null);
                    return new String[] {rs.getString(1), rs.getString(2)};
                } finally { ps.close(); }
            }
        });
    }

    public void completeTask(final String token, final long taskId) {
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("UPDATE pins_task SET done_flag='Y' WHERE task_id=? AND done_flag='N'");
                try { ps.setLong(1, taskId); if (ps.executeUpdate() != 1) { throw new ValidationException("Task not found or already done"); } } finally { ps.close(); }
                AuditService.record(c, uid, "TASK", String.valueOf(taskId), "COMPLETE", "OK", null);
                return null;
            }
        });
    }

    public java.util.List<String[]> openTasks(final String token) {
        return db.inTx(new Db.Work<java.util.List<String[]>>() {
            public java.util.List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT task_id,title,related_policy,TO_CHAR(due_date,'YYYY-MM-DD') FROM pins_task WHERE done_flag='N' ORDER BY due_date,task_id) WHERE ROWNUM <= 200");
                try {
                    ResultSet rs = ps.executeQuery();
                    java.util.List<String[]> out = new java.util.ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
