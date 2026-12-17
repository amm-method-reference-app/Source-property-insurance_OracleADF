package com.example.pins.svc;

import com.example.pins.rules.ValidationException;
import com.example.pins.rules.Validators;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class CustomerService {
    private final Db db; private final AuthService auth;
    public CustomerService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    public List<String[]> search(final String token, final String text) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                int max = auth.cfgInt(c, "search.max.rows", 200);
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT customer_id,customer_ref,full_name,email,phone FROM pins_customer "
                    + "WHERE (? IS NULL OR UPPER(full_name) LIKE ? OR customer_ref=?) ORDER BY customer_id) WHERE ROWNUM <= ?");
                try {
                    String t = text == null || text.trim().length() == 0 ? null : text.trim();
                    ps.setString(1, t); ps.setString(2, t == null ? null : "%" + t.toUpperCase().replace("%", "") + "%"); ps.setString(3, t); ps.setInt(4, max);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }

    public long create(final String token, final String name, final String email, final String phone, final java.util.Date dob) {
        final String n = Validators.requireText(name, "Name", 80);
        final String em = Validators.optionalEmail(email);
        if (dob == null || dob.after(new java.util.Date())) { throw new ValidationException("Date of birth is required and cannot be in the future"); }
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_WRITE");
                PreparedStatement dup = c.prepareStatement("SELECT COUNT(*) FROM pins_customer WHERE UPPER(full_name)=UPPER(?) AND dob=?");
                try {
                    dup.setString(1, n); dup.setDate(2, new Date(dob.getTime()));
                    ResultSet rs = dup.executeQuery(); rs.next();
                    if (rs.getInt(1) > 0) { throw new ValidationException("Possible duplicate customer (same name and date of birth)"); }
                } finally { dup.close(); }
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_customer(customer_id,customer_ref,full_name,email,phone,dob) VALUES (?,?,?,?,?,?)");
                try {
                    ps.setLong(1, id); ps.setString(2, "CUST" + String.format("%06d", id % 1000000)); ps.setString(3, n);
                    ps.setString(4, em); ps.setString(5, phone == null ? null : phone.trim()); ps.setDate(6, new Date(dob.getTime()));
                    ps.executeUpdate();
                } finally { ps.close(); }
                AuditService.record(c, uid, "CUSTOMER", String.valueOf(id), "CREATE", "OK", n);
                return id;
            }
        });
    }

    public void update(final String token, final long id, final String email, final String phone) {
        final String em = Validators.optionalEmail(email);
        db.inTx(new Db.Work<Void>() {
            public Void run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_WRITE");
                PreparedStatement ps = c.prepareStatement("UPDATE pins_customer SET email=?, phone=? WHERE customer_id=?");
                try {
                    ps.setString(1, em); ps.setString(2, phone); ps.setLong(3, id);
                    if (ps.executeUpdate() != 1) { throw new ValidationException("Customer not found"); }
                } finally { ps.close(); }
                AuditService.record(c, uid, "CUSTOMER", String.valueOf(id), "UPDATE", "OK", null);
                return null;
            }
        });
    }

    public long addProperty(final String token, final long customerId, final String address, final String city, final String region,
                            final int yearBuilt, final String construction, final long replacementValue, final boolean floodZone) {
        final String a = Validators.requireText(address, "Address", 120), ci = Validators.requireText(city, "City", 60), rg = Validators.requireText(region, "Region", 4);
        if (replacementValue <= 0) { throw new ValidationException("Replacement value must be positive"); }
        com.example.pins.rules.RatingEngine.constructionFactorPercent(construction);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "CUSTOMER_WRITE");
                long id = Db.nextId(c);
                PreparedStatement ps = c.prepareStatement("INSERT INTO pins_property(property_id,customer_id,address_line,city,region_code,year_built,construction,replacement_value,flood_zone) VALUES (?,?,?,?,?,?,?,?,?)");
                try {
                    ps.setLong(1, id); ps.setLong(2, customerId); ps.setString(3, a); ps.setString(4, ci); ps.setString(5, rg);
                    ps.setInt(6, yearBuilt); ps.setString(7, construction); ps.setLong(8, replacementValue); ps.setString(9, floodZone ? "Y" : "N");
                    ps.executeUpdate();
                } finally { ps.close(); }
                AuditService.record(c, uid, "PROPERTY", String.valueOf(id), "CREATE", "OK", a);
                return id;
            }
        });
    }

    /** Customer details with linked properties and policies. */
    public List<String[]> linkedPolicies(final String token, final long customerId) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "CUSTOMER_READ");
                PreparedStatement ps = c.prepareStatement("SELECT policy_no,status,sum_insured,premium FROM pins_policy WHERE customer_id=? ORDER BY policy_id");
                try {
                    ps.setLong(1, customerId);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { out.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
