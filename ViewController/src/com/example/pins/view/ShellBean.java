package com.example.pins.view;

import java.io.Serializable;

/** Session-scoped bean behind the dynamic region of main.jspx: it names the bounded task flow to show. */
public class ShellBean implements Serializable {
    private static final long serialVersionUID = 1L;
    private String flow = "dashboard";

    private void select(String f) { this.flow = f; }

    public void showDashboard() { select("dashboard"); }
    public void showCustomers() { select("customers"); }
    public void showPolicies() { select("policies"); }
    public void showClaims() { select("claims"); }
    public void showBilling() { select("billing"); }
    public void showReinsurance() { select("reinsurance"); }
    public void showLedger() { select("ledger"); }
    public void showAdmin() { select("admin"); }

    public String getFlow() { return flow; }

    /** Used as ${shell.dynamicTaskFlowId} in the taskFlow binding of mainPageDef.xml. */
    public String getDynamicTaskFlowId() {
        return "/WEB-INF/flows/" + flow + "-flow.xml#" + flow + "-flow";
    }
}
