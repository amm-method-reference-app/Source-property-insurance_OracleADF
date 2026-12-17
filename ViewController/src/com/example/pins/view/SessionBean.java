package com.example.pins.view;

import com.example.pins.am.PinsFacade;
import com.example.pins.rules.AccessDeniedException;
import com.example.pins.svc.AuthService;
import java.io.Serializable;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.faces.application.FacesMessage;
import javax.faces.context.FacesContext;

/**
 * Session-scoped bean (registered in adfc-config.xml as "sessionBean"). Holds the session token issued by AuthService,
 * never the password. The token is passed to the application module on every call; authorization happens there and in
 * the services, so these flags only decide which buttons are drawn.
 */
public class SessionBean implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final Logger LOG = Logger.getLogger("pins.view");

    private String username, password, token, role;
    private boolean busy;

    public String login() {
        if (busy) { return null; }
        busy = true;
        try {
            AuthService.Session s = PinsFacade.shared().auth.login(username, password == null ? new char[0] : password.toCharArray());
            token = s.token; role = s.role;
            return "main";
        } catch (AccessDeniedException e) {
            error("Sign-in failed. Check your user name and password, or wait if the account is locked.");
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "Login failed unexpectedly", e);
            error("The service is unavailable. Please try again later.");
        } finally { busy = false; password = null; }
        return null;
    }

    public String logout() {
        if (token != null) {
            try { PinsFacade.shared().auth.logout(token); } catch (RuntimeException e) { LOG.log(Level.WARNING, "Logout could not be recorded", e); }
        }
        token = null; role = null;
        FacesContext.getCurrentInstance().getExternalContext().invalidateSession();
        return "login";
    }

    private static void error(String m) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, m, null)); }

    public boolean isSignedIn() { return token != null; }
    public boolean isAdmin() { return "ADMIN".equals(role); }
    public boolean isCanQuote() { return isAdmin() || "UNDERWRITER".equals(role) || "AGENT".equals(role); }
    public boolean isCanUnderwrite() { return isAdmin() || "UNDERWRITER".equals(role); }
    /** Mirror the seeded permissions (db/02_seed.sql): CUSTOMER_WRITE = ADMIN, AGENT; POLICY_BIND = ADMIN, UNDERWRITER; POLICY_ADMIN and REFUND_APPROVE = ADMIN. Display only. */
    public boolean isCanCustomerWrite() { return isAdmin() || "AGENT".equals(role); }
    public boolean isCanBind() { return isAdmin() || "UNDERWRITER".equals(role); }
    public boolean isCanPolicyAdmin() { return isAdmin(); }
    public boolean isCanRefundApprove() { return isAdmin(); }
    public boolean isCanClaims(){ return isAdmin() || "ADJUSTER".equals(role); }
    public boolean isCanBilling() { return isAdmin() || "BILLING".equals(role); }
    public String getToken() { return token; }
    public String getRole() { return role; }
    public String getUsername() { return username; }
    public void setUsername(String u) { this.username = u; }
    public String getPassword() { return password; }
    public void setPassword(String p) { this.password = p; }
    public String getConnectionStatus() { try { return PinsFacade.shared().connectionStatus(); } catch (RuntimeException e) { return "UNAVAILABLE: " + e.getMessage(); } }
}
