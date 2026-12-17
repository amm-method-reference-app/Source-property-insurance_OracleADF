package com.example.pins.view;

import com.example.pins.am.PinsFacade;
import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.ValidationException;
import java.io.IOException;
import java.io.OutputStream;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/**
 * Document retrieval (/download?doc=ID) and CSV report export (/report?name=POLICIES&amp;status=ACTIVE).
 * Both use the signed-in user's token, so the same permission checks and audit rows apply as for the screens.
 */
public class ExportServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        HttpSession s = req.getSession(false);
        SessionBean sb = s == null ? null : (SessionBean) s.getAttribute("sessionBean");
        if (sb == null || !sb.isSignedIn()) { resp.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Sign in first"); return; }
        try {
            String path = req.getServletPath();
            if ("/download".equals(path)) { download(sb.getToken(), req, resp); }
            else if ("/report".equals(path)) { report(sb.getToken(), req, resp); }
            else { resp.sendError(HttpServletResponse.SC_NOT_FOUND); }
        } catch (AccessDeniedException e) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, e.getMessage());
        } catch (ValidationException e) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            log("Export failed", e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "The export could not be completed.");
        }
    }

    private void download(String token, HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String id = req.getParameter("doc");
        if (id == null || !id.matches("\\d{1,18}")) { throw new ValidationException("A numeric document id is required"); }
        PinsFacade f = PinsFacade.shared();
        String[] meta = f.documents.describe(token, Long.parseLong(id));
        byte[] data = f.documents.download(token, Long.parseLong(id));
        resp.setContentType(meta[1]);
        resp.setHeader("X-Content-Type-Options", "nosniff");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + meta[0].replaceAll("[^A-Za-z0-9._ -]", "_") + "\"");
        resp.setContentLength(data.length);
        OutputStream out = resp.getOutputStream();
        out.write(data);
        out.flush();
    }

    private void report(String token, HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = req.getParameter("name");
        if (name == null) { throw new ValidationException("Report name is required"); }
        String csv = PinsFacade.shared().reports.csv(token, name, req.getParameter("status"));
        byte[] data = csv.getBytes("UTF-8");
        resp.setContentType("text/csv; charset=UTF-8");
        resp.setHeader("X-Content-Type-Options", "nosniff");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + name.replaceAll("[^A-Za-z]", "") + ".csv\"");
        resp.setContentLength(data.length);
        resp.getOutputStream().write(data);
    }
}
