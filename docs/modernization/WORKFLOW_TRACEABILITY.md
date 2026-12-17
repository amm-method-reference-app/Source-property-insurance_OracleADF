# Workflow Traceability

Status: **statically derived from source, not executed.** Re-generate with `python -I tools/qa/gen-trace.py` after any change.

Every UI action in the eight bounded task flows is listed with the path it takes:

```
JSFF button  ->  page-definition methodAction (ADF Model)  ->  PinsAppModule client method (ADF BC)
             ->  service method (com.example.pins.svc)     ->  permission check + SQL tables + ledger journal + audit row
```

How to read the columns

* **Binding** – the `methodAction` id in `ViewController/src/com/example/pins/view/pageDefs/<flow>PageDef.xml`.
* **AM method** – method in `Model/src/com/example/pins/model/services/PinsAppModuleImpl.java`. Write methods delegate to a service; *loader* methods authorize the session and execute view objects (read-only SQL in `Model/src/com/example/pins/model/views/*.xml`).
* **Permission / tables / ledger / audit** – found by scanning the service method and the private helpers it calls. The scan is a text match, so a permission or table reached only through a helper in another class is not shown; treat it as a pointer into the source, not as proof.
* Every service call runs in one transaction (`Db.inTx`). A `ValidationException` or `AccessDeniedException` rolls back and writes a separate `REQUEST` / `REJECTED|DENIED` audit row.

## Actions

| Flow | UI action | Binding | AM method | Service call | Permission | Tables touched | Ledger journal | Audit |
|---|---|---|---|---|---|---|---|---|
| admin | Refresh | loadAdmin | `loadAdmin` | view-object query ConfigVO1, RolePermissionVO1, UserVO1 | ADMIN | read-only SQL in the view object | - | no |
| admin | Create user | createUser | `createUser` | `AdminService.createUser` | ADMIN | pins_role, pins_user | - | yes |
| admin | Activate | activateUser | `setUserActive` | `AdminService.setUserActive` | ADMIN | pins_user | - | yes |
| admin | Deactivate | deactivateUser | `setUserActive` | `AdminService.setUserActive` | ADMIN | pins_user | - | yes |
| admin | Save setting | saveConfig | `saveConfig` | `AdminService.setConfig` | ADMIN | pins_config | - | yes |
| admin | Change my password | changePassword | `changePassword` | `AuthService.changePassword` | (own session only) | pins_session, pins_user | - | yes |
| admin | Reset user password | resetPassword | `resetPassword` | `AuthService.resetPassword` | ADMIN | pins_user | - | yes |
| admin | Run job | runJob | `runJob` | `JobService.run` | JOB_RUN | pins_job_run | - | yes |
| admin | Show history | loadJobRuns | `loadJobRuns` | view-object query JobRunVO1 | JOB_RUN | read-only SQL in the view object | - | no |
| admin | Search audit | searchAudit | `searchAudit` | view-object query AuditVO1 | AUDIT_VIEW | read-only SQL in the view object | - | no |
| admin | Download POLICIES (CSV) | (servlet) | ExportServlet /report | `ReportService.csv` | REPORT | per report (pins_policy / pins_claim / pins_invoice / pins_job_run) | - | yes (REPORT EXPORT) |
| admin | Download CLAIMS (CSV) | (servlet) | ExportServlet /report | `ReportService.csv` | REPORT | per report (pins_policy / pins_claim / pins_invoice / pins_job_run) | - | yes (REPORT EXPORT) |
| admin | Download BILLING (CSV) | (servlet) | ExportServlet /report | `ReportService.csv` | REPORT | per report (pins_policy / pins_claim / pins_invoice / pins_job_run) | - | yes (REPORT EXPORT) |
| admin | Download JOBS (CSV) | (servlet) | ExportServlet /report | `ReportService.csv` | REPORT | per report (pins_policy / pins_claim / pins_invoice / pins_job_run) | - | yes (REPORT EXPORT) |
| billing | Search | searchInvoices | `searchInvoices` | view-object query InvoiceSearchVO1 | BILLING_WRITE | read-only SQL in the view object | - | no |
| billing | Record payment | payInvoice | `payInvoice` | `BillingService.pay` | BILLING_WRITE | pins_invoice, pins_invoice_payment | INVOICE_PAYMENT | yes |
| billing | Create plan | createPlan | `createPlan` | `FinanceService.createPlan` | BILLING_WRITE | pins_installment, pins_invoice, pins_pay_plan | - | yes |
| billing | Show installments | loadInstallments | `loadInstallments` | view-object query InstallmentVO1 | BILLING_WRITE | read-only SQL in the view object | - | no |
| billing | Pay installment | payInstallment | `payInstallment` | `BillingService.payInstallment` | BILLING_WRITE | pins_installment, pins_invoice, pins_invoice_payment, pins_pay_plan | INVOICE_PAYMENT | yes |
| billing | Load refunds | loadRefunds | `loadRefunds` | view-object query RefundVO1 | BILLING_WRITE | read-only SQL in the view object | - | no |
| billing | Request refund | requestRefund | `requestRefund` | `FinanceService.requestRefund` | BILLING_WRITE | pins_invoice, pins_refund | - | yes |
| billing | Approve | approveRefund | `decideRefund` | `FinanceService.decideRefund` | REFUND_APPROVE | pins_invoice, pins_refund | REFUND | yes |
| billing | Reject | rejectRefund | `decideRefund` | `FinanceService.decideRefund` | REFUND_APPROVE | pins_invoice, pins_refund | REFUND | yes |
| billing | Load commissions | loadCommissions | `loadCommissions` | view-object query CommissionVO1 | BILLING_WRITE | read-only SQL in the view object | - | no |
| billing | Accrue for active policies | accrueCommissions | `accrueCommissions` | `FinanceService.accrueCommissions` | BILLING_WRITE | pins_commission, pins_policy | COMMISSION | yes |
| billing | Mark paid | payCommission | `payCommission` | `FinanceService.markCommissionPaid` | BILLING_WRITE | pins_commission | COMMISSION | yes |
| claims | Search | searchClaims | `searchClaims` | view-object query ClaimSearchVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| claims | Lodge claim | lodgeClaim | `lodgeClaim` | `ClaimService.fnol` | CLAIM_WRITE | pins_claim, pins_policy | - | yes |
| claims | Assign | assignClaim | `assignClaim` | `ClaimService.assign` | CLAIM_WRITE | pins_claim, pins_user | - | yes |
| claims | Set reserve | setReserve | `setReserve` | `ClaimService.setReserve` | CLAIM_WRITE | pins_claim | - | yes |
| claims | Pay | payClaim | `payClaim` | `ClaimService.pay` | CLAIM_PAY | pins_claim, pins_claim_payment, pins_user | CLAIM_PAYMENT | yes |
| claims | Settle | settleClaim | `settleClaim` | `ClaimService.settle` | CLAIM_WRITE | pins_claim | - | yes |
| claims | Deny | denyClaim | `denyClaim` | `ClaimService.deny` | CLAIM_WRITE | pins_claim | - | yes |
| claims | Close | closeClaim | `closeClaim` | `ClaimService.close` | CLAIM_WRITE | pins_claim | - | yes |
| claims | Flag for fraud review | flagFraud | `flagFraud` | `ClaimService.flagFraud` | CLAIM_WRITE | pins_claim | - | yes |
| claims | Load recoveries | loadRecoveries | `loadRecoveries` | view-object query RecoveryVO1 | CLAIM_WRITE | read-only SQL in the view object | - | no |
| claims | Open recovery | openRecovery | `openRecovery` | `FinanceService.openRecovery` | CLAIM_WRITE | pins_claim, pins_recovery | - | yes |
| claims | Record receipt | receiveRecovery | `receiveRecovery` | `FinanceService.receiveRecovery` | CLAIM_WRITE | pins_recovery | RECOVERY | yes |
| customers | Search | searchCustomers | `searchCustomers` | view-object query CustomerSearchVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| customers | Create customer | createCustomer | `createCustomer` | `CustomerService.create` | CUSTOMER_WRITE | pins_customer | - | yes |
| customers | Update email and phone (uses the fields above) | updateCustomer | `updateCustomer` | `CustomerService.update` | CUSTOMER_WRITE | pins_customer | - | yes |
| customers | Add property (customer id above) | addProperty | `addProperty` | `CustomerService.addProperty` | CUSTOMER_WRITE | pins_property | - | yes |
| customers | Show properties and policies | loadCustomerDetails | `loadCustomerDetails` | view-object query CustomerPolicyVO1, CustomerPropertyVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| dashboard | Refresh | loadDashboard | `loadDashboard` | view-object query DashboardKpiVO1, NotificationVO1, TaskVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| dashboard | Complete task | completeTask | `completeTask` | `DocumentService.completeTask` | CUSTOMER_READ | pins_task | - | yes |
| dashboard | Mark read | markNotificationRead | `markNotificationRead` | `AdminService.markRead` | CUSTOMER_READ | pins_notification | - | via Db.inTx failure audit |
| ledger | Refresh | loadTrialBalance | `loadTrialBalance` | view-object query LedgerBalanceVO1 | LEDGER_VIEW | read-only SQL in the view object | - | no |
| ledger | Show entries | loadLedgerEntries | `loadLedgerEntries` | view-object query LedgerEntryVO1 | LEDGER_VIEW | read-only SQL in the view object | - | no |
| policies | Search | searchPolicies | `searchPolicies` | view-object query PolicySearchVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| policies | Create quote | quote | `quote` | `PolicyService.quote` | POLICY_QUOTE | pins_config, pins_moratorium, pins_notification, pins_policy, pins_policy_event, pins_property, pins_task, pins_user | - | yes |
| policies | Bind | bindPolicy | `bindPolicy` | `PolicyService.bind` | POLICY_BIND | pins_invoice, pins_policy, pins_policy_event | INVOICE | yes |
| policies | Activate | activatePolicy | `activatePolicy` | `PolicyService.activate` | POLICY_BIND | pins_policy, pins_policy_event | - | yes |
| policies | Endorse | endorsePolicy | `endorsePolicy` | `PolicyService.endorse` | POLICY_ADMIN | pins_policy, pins_policy_event, pins_property | - | yes |
| policies | Renew | renewPolicy | `renewPolicy` | `PolicyService.renew` | POLICY_QUOTE | pins_policy, pins_policy_event | - | yes |
| policies | Cancel | cancelPolicy | `cancelPolicy` | `PolicyService.cancel` | POLICY_ADMIN | pins_policy, pins_policy_event | - | yes |
| policies | Reinstate | reinstatePolicy | `reinstatePolicy` | `PolicyService.reinstate` | POLICY_ADMIN | pins_policy, pins_policy_event | - | yes |
| policies | Approve referral | approveReferral | `decideReferral` | `PolicyService.decideReferral` | UW_DECIDE | pins_policy, pins_policy_event | - | yes |
| policies | Decline referral | declineReferral | `decideReferral` | `PolicyService.decideReferral` | UW_DECIDE | pins_policy, pins_policy_event | - | yes |
| policies | Show | loadPolicyDetails | `loadPolicyDetails` | view-object query DocumentVO1, LetterVO1, PolicyEventVO1 | CUSTOMER_READ | read-only SQL in the view object | - | no |
| policies | Generate letter | generateLetter | `generateLetter` | `AdminService.generateLetter` | POLICY_QUOTE | pins_correspondence, pins_customer, pins_policy, pins_template | - | yes |
| policies | Store uploaded file | uploadDocument | `uploadDocument` | `DocumentService.upload` | POLICY_QUOTE | pins_document | - | yes |
| policies | Download (per document row) | (servlet) | ExportServlet /download | `DocumentService.download` | CUSTOMER_READ | pins_document, pins_audit | - | yes (DOCUMENT VIEW) |
| reinsurance | Refresh | loadReinsurance | `loadReinsurance` | view-object query CessionVO1, MoratoriumVO1, TreatyVO1 | UW_ADMIN | read-only SQL in the view object | - | no |
| reinsurance | Cede | cedePolicy | `cedePolicy` | `FinanceService.cedePolicy` | UW_ADMIN | pins_cession, pins_policy, pins_treaty | CESSION | yes |
| reinsurance | Add moratorium | addMoratorium | `addMoratorium` | `AdminService.addMoratorium` | UW_ADMIN | pins_moratorium | - | yes |
