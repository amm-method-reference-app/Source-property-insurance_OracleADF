package com.example.pins.tools;

import com.example.pins.svc.AuthService;
import com.example.pins.svc.Db;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Sets hashed passwords for seeded demo users. Usage: ProvisionUsers config.properties
 * The password is read from env PINS_DEMO_PASSWORD (never committed). Refuses unless the demo marker exists.
 */
public final class ProvisionUsers {
    private ProvisionUsers() { }

    public static void main(String[] args) throws SQLException {
        if (args.length != 1) { System.err.println("usage: ProvisionUsers <config.properties>"); System.exit(2); }
        String pw = System.getenv("PINS_DEMO_PASSWORD");
        if (pw == null) { System.err.println("Set PINS_DEMO_PASSWORD (min 10 chars, letters and digits)."); System.exit(2); }
        com.example.pins.rules.PasswordHasher.requireStrong(pw.toCharArray());
        Db db = new Db(args[0]);
        Connection c = db.open();
        try {
            PreparedStatement m = c.prepareStatement("SELECT COUNT(*) FROM pins_marker WHERE title='PINS_DEMO_DATABASE_SYNTHETIC'");
            ResultSet rs = m.executeQuery(); rs.next();
            if (rs.getInt(1) != 1) { throw new IllegalStateException("Refusing: not the labeled demo database"); }
            PreparedStatement q = c.prepareStatement("SELECT user_id FROM pins_user WHERE pw_hash IS NULL");
            ResultSet users = q.executeQuery();
            int n = 0;
            while (users.next()) { AuthService.setPassword(c, users.getLong(1), pw.toCharArray()); n++; }
            c.commit();
            System.out.println("Provisioned " + n + " users without passwords.");
        } finally { Db.close(c); }
    }
}
