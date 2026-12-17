package com.example.pins.tools;

import com.example.pins.svc.AuthService;
import com.example.pins.svc.Db;
import com.example.pins.svc.JobService;

/** Command line entry for scheduled runs: JobRunner config.properties JOB_NAME. Credentials: PINS_BATCH_USER / PINS_BATCH_PASSWORD env. */
public final class JobRunner {
    private JobRunner() { }

    public static void main(String[] args) {
        if (args.length != 2) { System.err.println("usage: JobRunner <config.properties> <JOB>"); System.exit(2); }
        String u = System.getenv("PINS_BATCH_USER"), p = System.getenv("PINS_BATCH_PASSWORD");
        if (u == null || p == null) { System.err.println("PINS_BATCH_USER and PINS_BATCH_PASSWORD are required"); System.exit(2); }
        Db db = new Db(args[0]);
        AuthService auth = new AuthService(db);
        AuthService.Session s = auth.login(u, p.toCharArray());
        try {
            int n = new JobService(db, auth).run(s.token, args[1]);
            System.out.println(args[1] + " affected " + n + " rows");
        } catch (RuntimeException e) {
            System.err.println(args[1] + " FAILED: " + e.getMessage());
            System.exit(1);
        } finally { auth.logout(s.token); }
    }
}
