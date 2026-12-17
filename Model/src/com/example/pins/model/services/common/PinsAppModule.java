package com.example.pins.model.services.common;

import java.util.Date;
import oracle.jbo.ApplicationModule;

/** Client interface of PinsAppModule: every method the UI may call through the ADF Model (see PinsAppModule.xml, ClientInterface). */
public interface PinsAppModule extends ApplicationModule {
    void createCustomer(java.lang.String token, java.lang.String name, java.lang.String email, java.lang.String phone, java.util.Date dob);
    void updateCustomer(java.lang.String token, java.lang.String customerId, java.lang.String email, java.lang.String phone);
    void addProperty(java.lang.String token, java.lang.String customerId, java.lang.String address, java.lang.String city, java.lang.String region, java.lang.String yearBuilt, java.lang.String construction, java.lang.String replacementValue, java.lang.Boolean floodZone);
    void quote(java.lang.String token, java.lang.String propertyId, java.lang.String sumInsured, java.lang.String deductible, java.util.Date effectiveDate);
    void bindPolicy(java.lang.String token, java.lang.String policyId);
    void activatePolicy(java.lang.String token, java.lang.String policyId);
    void cancelPolicy(java.lang.String token, java.lang.String policyId, java.lang.String note);
    void reinstatePolicy(java.lang.String token, java.lang.String policyId, java.lang.String note);
    void endorsePolicy(java.lang.String token, java.lang.String policyId, java.lang.String newSumInsured);
    void renewPolicy(java.lang.String token, java.lang.String policyId);
    void decideReferral(java.lang.String token, java.lang.String policyId, java.lang.Boolean approve, java.lang.String note);
    void generateLetter(java.lang.String token, java.lang.String policyId, java.lang.String templateCode);
    void uploadDocument(java.lang.String token, java.lang.String policyId, java.lang.String fileName, java.lang.String contentType, byte[] data);
    void lodgeClaim(java.lang.String token, java.lang.String policyId, java.util.Date lossDate, java.lang.String description);
    void assignClaim(java.lang.String token, java.lang.String claimId, java.lang.String adjusterId);
    void setReserve(java.lang.String token, java.lang.String claimId, java.lang.String reserve);
    void payClaim(java.lang.String token, java.lang.String claimId, java.lang.String amount);
    void settleClaim(java.lang.String token, java.lang.String claimId);
    void denyClaim(java.lang.String token, java.lang.String claimId);
    void closeClaim(java.lang.String token, java.lang.String claimId);
    void flagFraud(java.lang.String token, java.lang.String claimId);
    void openRecovery(java.lang.String token, java.lang.String claimId, java.lang.String kind, java.lang.String amount);
    void receiveRecovery(java.lang.String token, java.lang.String recoveryId, java.lang.String amount);
    void payInvoice(java.lang.String token, java.lang.String invoiceId, java.lang.String amount);
    void payInstallment(java.lang.String token, java.lang.String installmentId);
    void createPlan(java.lang.String token, java.lang.String invoiceId, java.lang.String installments);
    void requestRefund(java.lang.String token, java.lang.String invoiceId, java.lang.String amount, java.lang.String note);
    void decideRefund(java.lang.String token, java.lang.String refundId, java.lang.Boolean approve);
    void accrueCommissions(java.lang.String token);
    void payCommission(java.lang.String token, java.lang.String commissionId);
    void cedePolicy(java.lang.String token, java.lang.String policyId, java.lang.String treatyId);
    void addMoratorium(java.lang.String token, java.lang.String region, java.util.Date startDate, java.util.Date endDate, java.lang.String note);
    void createUser(java.lang.String token, java.lang.String username, java.lang.String role);
    void setUserActive(java.lang.String token, java.lang.String userId, java.lang.Boolean active);
    void saveConfig(java.lang.String token, java.lang.String cfgKey, java.lang.String cfgValue);
    void resetPassword(java.lang.String token, java.lang.String userId, java.lang.String newPassword);
    void changePassword(java.lang.String token, java.lang.String oldPassword, java.lang.String newPassword);
    String runJob(java.lang.String token, java.lang.String jobName);
    void completeTask(java.lang.String token, java.lang.String taskId);
    void markNotificationRead(java.lang.String token, java.lang.String notificationId);
    void loadAdmin(java.lang.String token);
    void loadCommissions(java.lang.String token);
    void loadCustomerDetails(java.lang.String token, java.lang.String customerId);
    void loadDashboard(java.lang.String token);
    void loadInstallments(java.lang.String token, java.lang.String planId);
    void loadJobRuns(java.lang.String token);
    void loadLedgerEntries(java.lang.String token, java.lang.String refType, java.lang.String refId);
    void loadPolicyDetails(java.lang.String token, java.lang.String policyId);
    void loadRecoveries(java.lang.String token);
    void loadRefunds(java.lang.String token);
    void loadReinsurance(java.lang.String token);
    void loadTrialBalance(java.lang.String token);
    void searchAudit(java.lang.String token, java.lang.String entity, java.lang.String outcome);
    void searchClaims(java.lang.String token, java.lang.String status, java.lang.Boolean fraudOnly);
    void searchCustomers(java.lang.String token, java.lang.String searchText);
    void searchInvoices(java.lang.String token, java.lang.String status);
    void searchPolicies(java.lang.String token, java.lang.String status, java.lang.String searchText);
}

