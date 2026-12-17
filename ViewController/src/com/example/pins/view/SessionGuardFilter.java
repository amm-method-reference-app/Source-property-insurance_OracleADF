package com.example.pins.view;

import java.io.IOException;
import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/** Redirects anonymous users to the login page. The authoritative checks remain in the service layer. */
public class SessionGuardFilter implements Filter {
    public void init(FilterConfig cfg) { }
    public void destroy() { }

    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain) throws IOException, ServletException {
        HttpServletRequest r = (HttpServletRequest) req;
        String path = r.getRequestURI();
        boolean open = path.endsWith("/login.jspx") || path.indexOf("/afr/") >= 0 || path.indexOf("/adf/") >= 0;
        HttpSession s = r.getSession(false);
        SessionBean sb = s == null ? null : (SessionBean) s.getAttribute("sessionBean");
        if (open || (sb != null && sb.isSignedIn())) { chain.doFilter(req, res); return; }
        ((HttpServletResponse) res).sendRedirect(r.getContextPath() + "/faces/login.jspx");
    }
}
