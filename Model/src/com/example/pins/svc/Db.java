package com.example.pins.svc;

import java.io.FileInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;

/**
 * Connection factory and tiny JDBC helpers. Two modes:
 * (1) container mode: a JNDI DataSource (java:comp/env/jdbc/pinsDS), used inside WebLogic;
 * (2) standalone mode: a properties file with a loopback JDBC URL, used by tests and batch tools.
 * Credentials never live in source; standalone credentials come from the environment.
 */
public class Db {
    public static final String DEFAULT_JNDI = "java:comp/env/jdbc/pinsDS";

    private final DataSource dataSource;
    private final String url, user, password;
    private final Properties cfg = new Properties();

    /** Standalone mode. */
    public Db(String configPath) {
        try {
            FileInputStream in = new FileInputStream(configPath);
            try { cfg.load(in); } finally { in.close(); }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read config " + configPath + ": " + e.getMessage(), e);
        }
        this.dataSource = null;
        this.url = env("PINS_DB_URL", cfg.getProperty("db.url"));
        this.user = env("PINS_DB_USER", cfg.getProperty("db.user"));
        this.password = env("PINS_DB_PASSWORD", cfg.getProperty("db.password"));
        if (url == null || user == null || password == null) { throw new IllegalStateException("db.url, db.user and db.password (or PINS_DB_* env) are required"); }
        if (!(url.indexOf("localhost") >= 0 || url.indexOf("127.0.0.1") >= 0)) { throw new IllegalStateException("Demo app only connects to a local database"); }
    }

    /** Container mode: look the DataSource up in JNDI. */
    public static Db fromJndi(String jndiName) {
        try {
            DataSource ds = (DataSource) new InitialContext().lookup(jndiName);
            return new Db(ds);
        } catch (NamingException e) {
            throw new IllegalStateException("JNDI DataSource " + jndiName + " not found: " + e.getMessage(), e);
        }
    }

    public Db(DataSource ds) {
        if (ds == null) { throw new IllegalArgumentException("DataSource is required"); }
        this.dataSource = ds; this.url = null; this.user = null; this.password = null;
    }

    private static String env(String name, String fallback) { String v = System.getenv(name); return v != null ? v : fallback; }

    public String setting(String key, String def) { return cfg.getProperty(key, def); }

    public Connection open() throws SQLException {
        Connection c = dataSource != null ? dataSource.getConnection() : DriverManager.getConnection(url, user, password);
        c.setAutoCommit(false);
        return c;
    }

    public static long nextId(Connection c) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT pins_seq.NEXTVAL FROM dual");
        try { ResultSet rs = ps.executeQuery(); rs.next(); return rs.getLong(1); } finally { ps.close(); }
    }

    public static void close(Connection c) { if (c != null) { try { c.close(); } catch (SQLException ignored) { /* nothing to do */ } } }
    public static void rollback(Connection c) { if (c != null) { try { c.rollback(); } catch (SQLException ignored) { /* already failed */ } } }

    /** Work unit executed inside one transaction: commit on success, rollback on any failure. */
    public interface Work<T> { T run(Connection c) throws SQLException; }

    public <T> T inTx(Work<T> w) {
        Connection c = null;
        try {
            c = open();
            T r = w.run(c);
            c.commit();
            return r;
        } catch (SQLException e) {
            rollback(c);
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            rollback(c);
            auditFailure(e);
            throw e;
        } finally { close(c); }
    }

    /** Rule and permission failures rolled back the business change; record them in their own transaction. Never masks the original error. */
    private void auditFailure(RuntimeException e) {
        boolean denied = e instanceof com.example.pins.rules.AccessDeniedException;
        if (!denied && !(e instanceof com.example.pins.rules.ValidationException)) { return; }
        Connection a = null;
        try {
            a = open();
            AuditService.record(a, null, "REQUEST", null, denied ? "DENIED" : "REJECTED", denied ? "DENIED" : "REJECTED", e.getMessage());
            a.commit();
        } catch (SQLException ignored) { rollback(a); } catch (RuntimeException ignored) { rollback(a); } finally { close(a); }
    }
}
