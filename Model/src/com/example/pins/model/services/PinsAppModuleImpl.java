package com.example.pins.model.services;

import com.example.pins.am.PinsFacade;
import com.example.pins.model.services.common.PinsAppModule;
import com.example.pins.rules.AccessDeniedException;
import com.example.pins.rules.Money;
import com.example.pins.rules.ValidationException;
import java.util.Date;
import oracle.jbo.JboException;
import oracle.jbo.ViewObject;
import oracle.jbo.server.ApplicationModuleImpl;

/**
 * Application module for the PINS UI. Business rules, authorization, transactions and audit stay in the service layer
 * (com.example.pins.svc) behind PinsFacade; this class is the ADF Model boundary:
 *  - write methods delegate to the services and convert rule/permission failures into JboException (shown to the user);
 *  - loader methods authorize the session token, then fill the view objects' bind variables. Every view object has an
 *    Authorized bind that is only set to Y by a loader after the permission check, so an unauthorised iterator returns no rows.
 */
public class PinsAppModuleImpl extends ApplicationModuleImpl implements PinsAppModule {
    /** This is the default constructor (do not remove). */
    public PinsAppModuleImpl() { }

    private static PinsFacade f() { return PinsFacade.shared(); }

    private static long n(String text) {
        if (text == null || !text.trim().matches("\\d{1,18}")) { throw new ValidationException("A whole number is required: " + (text == null ? "(empty)" : text)); }
        return Long.parseLong(text.trim());
    }

    private static String blankToNull(String s) { return s == null || s.trim().length() == 0 ? null : s.trim(); }

    private static JboException wrap(RuntimeException e) {
        if (e instanceof JboException) { return (JboException) e; }
        if (e instanceof ValidationException || e instanceof AccessDeniedException) { return new JboException(e.getMessage()); }
        java.util.logging.Logger.getLogger("pins.am").log(java.util.logging.Level.SEVERE, "Operation failed", e);
        return new JboException("The operation could not be completed. See the server log.");
    }

    private static final String[] INSTANCES = {"CustomerSearchVO1", "CustomerPolicyVO1", "CustomerPropertyVO1", "PolicySearchVO1", "PolicyEventVO1", "DocumentVO1", "LetterVO1", "ClaimSearchVO1", "RecoveryVO1", "InvoiceSearchVO1", "InstallmentVO1", "RefundVO1", "CommissionVO1", "LedgerBalanceVO1", "LedgerEntryVO1", "TreatyVO1", "CessionVO1", "MoratoriumVO1", "UserVO1", "RolePermissionVO1", "ConfigVO1", "JobRunVO1", "AuditVO1", "TaskVO1", "NotificationVO1", "DashboardKpiVO1"};

    /** Re-runs every view object that is already showing data, so tables reflect a write that just committed. Never throws. */
    private void refreshOpenViews() {
        for (String name : INSTANCES) {
            try { ViewObject vo = findViewObject(name); if (vo != null && vo.isExecuted()) { vo.executeQuery(); } }
            catch (RuntimeException ignored) { /* the next explicit load will report any problem */ }
        }
    }

    /** Authorizes the token, then sets the Authorized bind (and row limit) on each view object instance and runs its query. */
    private void open(String viewInstance, String token, String permission, String[][] binds) {
        long uid = f().auth.check(token, permission);
        ViewObject vo = findViewObject(viewInstance);
        if (vo == null) { throw new JboException("View instance not found: " + viewInstance); }
        vo.setMaxFetchSize(f().auth.searchLimit());
        vo.setNamedWhereClauseParam("Authorized", "Y");
        for (String[] b : binds) { vo.setNamedWhereClauseParam(b[0], "UserId".equals(b[0]) ? String.valueOf(uid) : b[1]); }
        vo.executeQuery();
    }

    public void createCustomer(java.lang.String token, java.lang.String name, java.lang.String email, java.lang.String phone, java.util.Date dob) {
        try { f().customers.create(token, name, email, phone, dob); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void updateCustomer(java.lang.String token, java.lang.String customerId, java.lang.String email, java.lang.String phone) {
        try { f().customers.update(token, n(customerId), email, phone); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void addProperty(java.lang.String token, java.lang.String customerId, java.lang.String address, java.lang.String city, java.lang.String region, java.lang.String yearBuilt, java.lang.String construction, java.lang.String replacementValue, java.lang.Boolean floodZone) {
        try { f().customers.addProperty(token, n(customerId), address, city, region, (int) n(yearBuilt), construction, Money.parse(replacementValue), floodZone != null && floodZone.booleanValue()); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void quote(java.lang.String token, java.lang.String propertyId, java.lang.String sumInsured, java.lang.String deductible, java.util.Date effectiveDate) {
        try { f().policies.quote(token, n(propertyId), Money.parse(sumInsured), Money.parse(deductible), effectiveDate); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void bindPolicy(java.lang.String token, java.lang.String policyId) {
        try { f().policies.bind(token, n(policyId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void activatePolicy(java.lang.String token, java.lang.String policyId) {
        try { f().policies.activate(token, n(policyId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void cancelPolicy(java.lang.String token, java.lang.String policyId, java.lang.String note) {
        try { f().policies.cancel(token, n(policyId), note); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void reinstatePolicy(java.lang.String token, java.lang.String policyId, java.lang.String note) {
        try { f().policies.reinstate(token, n(policyId), note); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void endorsePolicy(java.lang.String token, java.lang.String policyId, java.lang.String newSumInsured) {
        try { f().policies.endorse(token, n(policyId), Money.parse(newSumInsured)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void renewPolicy(java.lang.String token, java.lang.String policyId) {
        try { f().policies.renew(token, n(policyId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void decideReferral(java.lang.String token, java.lang.String policyId, java.lang.Boolean approve, java.lang.String note) {
        try { f().policies.decideReferral(token, n(policyId), approve != null && approve.booleanValue(), note); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void generateLetter(java.lang.String token, java.lang.String policyId, java.lang.String templateCode) {
        try { f().admin.generateLetter(token, n(policyId), templateCode); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void uploadDocument(java.lang.String token, java.lang.String policyId, java.lang.String fileName, java.lang.String contentType, byte[] data) {
        try { f().documents.upload(token, n(policyId), fileName, contentType, data); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void lodgeClaim(java.lang.String token, java.lang.String policyId, java.util.Date lossDate, java.lang.String description) {
        try { f().claims.fnol(token, n(policyId), lossDate, description); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void assignClaim(java.lang.String token, java.lang.String claimId, java.lang.String adjusterId) {
        try { f().claims.assign(token, n(claimId), n(adjusterId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void setReserve(java.lang.String token, java.lang.String claimId, java.lang.String reserve) {
        try { f().claims.setReserve(token, n(claimId), Money.parse(reserve)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void payClaim(java.lang.String token, java.lang.String claimId, java.lang.String amount) {
        try { f().claims.pay(token, n(claimId), Money.parse(amount)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void settleClaim(java.lang.String token, java.lang.String claimId) {
        try { f().claims.settle(token, n(claimId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void denyClaim(java.lang.String token, java.lang.String claimId) {
        try { f().claims.deny(token, n(claimId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void closeClaim(java.lang.String token, java.lang.String claimId) {
        try { f().claims.close(token, n(claimId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void flagFraud(java.lang.String token, java.lang.String claimId) {
        try { f().claims.flagFraud(token, n(claimId), true); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void openRecovery(java.lang.String token, java.lang.String claimId, java.lang.String kind, java.lang.String amount) {
        try { f().finance.openRecovery(token, n(claimId), kind, Money.parse(amount)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void receiveRecovery(java.lang.String token, java.lang.String recoveryId, java.lang.String amount) {
        try { f().finance.receiveRecovery(token, n(recoveryId), Money.parse(amount)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void payInvoice(java.lang.String token, java.lang.String invoiceId, java.lang.String amount) {
        try { f().billing.pay(token, n(invoiceId), Money.parse(amount)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void payInstallment(java.lang.String token, java.lang.String installmentId) {
        try { f().billing.payInstallment(token, n(installmentId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void createPlan(java.lang.String token, java.lang.String invoiceId, java.lang.String installments) {
        try { f().finance.createPlan(token, n(invoiceId), (int) n(installments)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void requestRefund(java.lang.String token, java.lang.String invoiceId, java.lang.String amount, java.lang.String note) {
        try { f().finance.requestRefund(token, n(invoiceId), Money.parse(amount), note); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void decideRefund(java.lang.String token, java.lang.String refundId, java.lang.Boolean approve) {
        try { f().finance.decideRefund(token, n(refundId), approve != null && approve.booleanValue()); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void accrueCommissions(java.lang.String token) {
        try { f().finance.accrueCommissions(token); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void payCommission(java.lang.String token, java.lang.String commissionId) {
        try { f().finance.markCommissionPaid(token, n(commissionId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void cedePolicy(java.lang.String token, java.lang.String policyId, java.lang.String treatyId) {
        try { f().finance.cedePolicy(token, n(policyId), n(treatyId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void addMoratorium(java.lang.String token, java.lang.String region, java.util.Date startDate, java.util.Date endDate, java.lang.String note) {
        try { f().admin.addMoratorium(token, region, startDate, endDate, note); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void createUser(java.lang.String token, java.lang.String username, java.lang.String role) {
        try { f().admin.createUser(token, username, role); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void setUserActive(java.lang.String token, java.lang.String userId, java.lang.Boolean active) {
        try { f().admin.setUserActive(token, n(userId), active != null && active.booleanValue()); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void saveConfig(java.lang.String token, java.lang.String cfgKey, java.lang.String cfgValue) {
        try { f().admin.setConfig(token, cfgKey, cfgValue); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void resetPassword(java.lang.String token, java.lang.String userId, java.lang.String newPassword) {
        try { f().auth.resetPassword(token, n(userId), newPassword == null ? null : newPassword.toCharArray()); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void changePassword(java.lang.String token, java.lang.String oldPassword, java.lang.String newPassword) {
        try { f().auth.changePassword(token, oldPassword == null ? null : oldPassword.toCharArray(), newPassword == null ? null : newPassword.toCharArray()); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public String runJob(java.lang.String token, java.lang.String jobName) {
        try { String r = jobName + " affected " + f().jobs.run(token, jobName) + " rows"; refreshOpenViews(); return r; } catch (RuntimeException e) { throw wrap(e); }
    }

    public void completeTask(java.lang.String token, java.lang.String taskId) {
        try { f().documents.completeTask(token, n(taskId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void markNotificationRead(java.lang.String token, java.lang.String notificationId) {
        try { f().admin.markRead(token, n(notificationId)); refreshOpenViews(); } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadAdmin(java.lang.String token) {
        try {
            open("UserVO1", token, "ADMIN", new String[0][]);
            open("RolePermissionVO1", token, "ADMIN", new String[0][]);
            open("ConfigVO1", token, "ADMIN", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadCommissions(java.lang.String token) {
        try {
            open("CommissionVO1", token, "BILLING_WRITE", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadCustomerDetails(java.lang.String token, java.lang.String customerId) {
        try {
            open("CustomerPolicyVO1", token, "CUSTOMER_READ", new String[][] {{"CustomerId", String.valueOf(n(customerId))}});
            open("CustomerPropertyVO1", token, "CUSTOMER_READ", new String[][] {{"CustomerId", String.valueOf(n(customerId))}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadDashboard(java.lang.String token) {
        try {
            open("TaskVO1", token, "CUSTOMER_READ", new String[0][]);
            open("NotificationVO1", token, "CUSTOMER_READ", new String[][] {{"UserId", null}});
            open("DashboardKpiVO1", token, "CUSTOMER_READ", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadInstallments(java.lang.String token, java.lang.String planId) {
        try {
            open("InstallmentVO1", token, "BILLING_WRITE", new String[][] {{"PlanId", String.valueOf(n(planId))}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadJobRuns(java.lang.String token) {
        try {
            open("JobRunVO1", token, "JOB_RUN", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadLedgerEntries(java.lang.String token, java.lang.String refType, java.lang.String refId) {
        try {
            open("LedgerEntryVO1", token, "LEDGER_VIEW", new String[][] {{"RefType", blankToNull(refType)}, {"RefId", String.valueOf(n(refId))}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadPolicyDetails(java.lang.String token, java.lang.String policyId) {
        try {
            open("PolicyEventVO1", token, "CUSTOMER_READ", new String[][] {{"PolicyId", String.valueOf(n(policyId))}});
            open("DocumentVO1", token, "CUSTOMER_READ", new String[][] {{"PolicyId", String.valueOf(n(policyId))}});
            open("LetterVO1", token, "CUSTOMER_READ", new String[][] {{"PolicyId", String.valueOf(n(policyId))}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadRecoveries(java.lang.String token) {
        try {
            open("RecoveryVO1", token, "CLAIM_WRITE", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadRefunds(java.lang.String token) {
        try {
            open("RefundVO1", token, "BILLING_WRITE", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadReinsurance(java.lang.String token) {
        try {
            open("TreatyVO1", token, "UW_ADMIN", new String[0][]);
            open("CessionVO1", token, "UW_ADMIN", new String[0][]);
            open("MoratoriumVO1", token, "UW_ADMIN", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void loadTrialBalance(java.lang.String token) {
        try {
            open("LedgerBalanceVO1", token, "LEDGER_VIEW", new String[0][]);
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void searchAudit(java.lang.String token, java.lang.String entity, java.lang.String outcome) {
        try {
            open("AuditVO1", token, "AUDIT_VIEW", new String[][] {{"Entity", blankToNull(entity)}, {"Outcome", blankToNull(outcome)}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void searchClaims(java.lang.String token, java.lang.String status, java.lang.Boolean fraudOnly) {
        try {
            open("ClaimSearchVO1", token, "CUSTOMER_READ", new String[][] {{"Status", blankToNull(status)}, {"FraudOnly", fraudOnly != null && fraudOnly.booleanValue() ? "Y" : "N"}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void searchCustomers(java.lang.String token, java.lang.String searchText) {
        try {
            open("CustomerSearchVO1", token, "CUSTOMER_READ", new String[][] {{"SearchText", blankToNull(searchText)}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void searchInvoices(java.lang.String token, java.lang.String status) {
        try {
            open("InvoiceSearchVO1", token, "BILLING_WRITE", new String[][] {{"Status", blankToNull(status)}});
        } catch (RuntimeException e) { throw wrap(e); }
    }

    public void searchPolicies(java.lang.String token, java.lang.String status, java.lang.String searchText) {
        try {
            open("PolicySearchVO1", token, "CUSTOMER_READ", new String[][] {{"Status", blankToNull(status)}, {"SearchText", blankToNull(searchText)}});
        } catch (RuntimeException e) { throw wrap(e); }
    }
}

