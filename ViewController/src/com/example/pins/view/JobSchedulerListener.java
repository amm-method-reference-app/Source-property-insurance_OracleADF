package com.example.pins.view;

import com.example.pins.am.PinsFacade;
import com.example.pins.svc.AuthService;
import com.example.pins.svc.JobService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;

/**
 * In-process scheduler. Enabled only when PINS_BATCH_USER and PINS_BATCH_PASSWORD are set and the system property
 * pins.jobs.intervalMinutes is greater than zero. Every run signs in as the batch user, runs the jobs, and signs out;
 * each run is recorded in pins_job_run. Stops with the web application.
 */
public class JobSchedulerListener implements ServletContextListener {
    private static final Logger LOG = Logger.getLogger("pins.scheduler");
    private ScheduledExecutorService pool;

    public void contextInitialized(ServletContextEvent e) {
        int minutes = Integer.getInteger("pins.jobs.intervalMinutes", 0);
        final String user = System.getenv("PINS_BATCH_USER"), pw = System.getenv("PINS_BATCH_PASSWORD");
        if (minutes <= 0 || user == null || pw == null) { LOG.info("Job scheduler disabled"); return; }
        pool = Executors.newSingleThreadScheduledExecutor();
        pool.scheduleWithFixedDelay(new Runnable() { public void run() { runAll(user, pw); } }, 1, minutes, TimeUnit.MINUTES);
        LOG.info("Job scheduler every " + minutes + " minutes");
    }

    static void runAll(String user, String pw) {
        PinsFacade f = PinsFacade.shared();
        AuthService.Session s = null;
        try {
            s = f.auth.login(user, pw.toCharArray());
            for (String job : JobService.JOBS) {
                try { int n = f.jobs.run(s.token, job); LOG.info(job + " ok, rows " + n); }
                catch (RuntimeException ex) { LOG.log(Level.SEVERE, job + " failed", ex); }
            }
        } catch (RuntimeException ex) {
            LOG.log(Level.SEVERE, "Scheduled run could not sign in or start", ex);
        } finally {
            if (s != null) { try { f.auth.logout(s.token); } catch (RuntimeException ignored) { /* best effort */ } }
        }
    }

    public void contextDestroyed(ServletContextEvent e) { if (pool != null) { pool.shutdownNow(); } }
}
