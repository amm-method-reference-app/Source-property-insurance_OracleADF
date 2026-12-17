# Functional Inventory

What the source implements, by business area, and where. "Verified" would mean executed; **nothing here is verified by execution**. UI column = bounded task flow; every action is wired to an AM method and a service (see WORKFLOW_TRACEABILITY.md for the generated per-button table).

| Area | Capability | Service / rules | UI flow (visible to) | Notes |
|---|---|---|---|---|
| Authentication | Login, logout, idle expiry, lockout, change own password, admin reset | `AuthService`, `PasswordHasher` | `login.jspx`; Admin flow (admin) | token kept in `SessionBean` |
| Customers | Search, create, update contact, duplicate check, linked properties and policies | `CustomerService` | customers (all signed-in roles read; ADMIN/UNDERWRITER/AGENT write) | |
| Properties | Add property with construction, age, flood zone, replacement value | `CustomerService.addProperty` | customers | |
| Policies | Search, quote, bind, activate, endorse, renew, cancel, reinstate, history, letters | `PolicyService`, `RatingEngine`, `PolicyStatus` | policies | status machine in BUSINESS_RULES |
| Underwriting | Rating, referral queue (task + notification), referral decision, moratoria, reinsurance info | `PolicyService`, `AdminService`, `FinanceService` | policies, reinsurance (admin, underwriter) | no separate rating-table maintenance screen: factors are code constants |
| Claims | FNOL, search, assign, reserve, pay, settle, deny, close, fraud flag | `ClaimService`, `ClaimStatus` | claims (admin, adjuster) | approval limit `claim.pay.approval.limit` |
| Recoveries | Open subrogation/salvage, record receipts | `FinanceService` | claims | |
| Billing | Invoice search, payment, payment plans, installment payment | `BillingService`, `FinanceService.createPlan` | billing (admin, billing) | |
| Refunds | Request, approve/reject by a different approver | `FinanceService` | billing | `REFUND_APPROVE` is ADMIN-only in seed |
| Commissions | Accrue for active policies, mark paid | `FinanceService` | billing | agent recorded = user who ran the accrual (see limitations) |
| Reinsurance | Treaties, cede policy, cessions list | `FinanceService`, `FinanceRules.cede` | reinsurance | treaties are seed data; no treaty maintenance screen |
| Financial ledger | Double-entry postings for every money movement, trial balance, entries by business record, balance check job | `LedgerService`, `LedgerRules` | ledger (admin, billing) | no manual journals, no reversals |
| Documents | Upload (text/PDF <= 1 MB), list, download | `DocumentService`, `ExportServlet /download` | policies | stored as BLOB |
| Correspondence | Letters from templates with placeholders | `AdminService.generateLetter`, `FinanceRules.render` | policies | 3 templates seeded |
| Tasks / notifications | Open task list, complete task, my notifications, mark read | `DocumentService`, `AdminService` | dashboard | tasks created by referral and renewal job |
| Reporting | CSV: POLICIES, CLAIMS, BILLING, JOBS; dashboard counts | `ReportService`, `AdminService.dashboard` | admin (reports), dashboard | no print/preview |
| Administration | Users (create, (de)activate, reset password), settings, role-permission view, moratoria | `AdminService` | admin, reinsurance | |
| Audit | Search by entity/outcome; every write and every rejected/denied call is recorded | `AuditService`, `Db.auditFailure` | admin | |
| Batch jobs | EXPIRE_POLICIES, MARK_OVERDUE, RENEWAL_QUOTES, FRAUD_SCAN, RESERVE_SWEEP, LEDGER_CHECK | `JobService` | admin (run, history); `JobSchedulerListener`; `tools.JobRunner` | |
| Operations | Connection status, dashboard KPIs, job history | `PinsFacade.connectionStatus`, `AdminService.dashboard` | shell header, dashboard | |

## Counts (measured by scripts; see `docs/SOURCE_INVENTORY.md` for the generated file list)

* Bounded task flows: 8. JSFF fragments: 8. Page definitions: 9 (8 + main). Application module client methods: 57 (all bound in a page definition). View objects: 26.
* Services: 13 classes in `svc` + `PinsFacade`. Pure rule classes: 10.
* Batch jobs: 6. Servlets/filters/listeners: `ExportServlet`, `SessionGuardFilter`, `JobSchedulerListener`.
* Tables: 30. Roles: 5. Permissions in use: 16 distinct strings.

## Role visibility (UI gating only; services re-check permissions)

| Flow | ADMIN | UNDERWRITER | ADJUSTER | BILLING | AGENT |
|---|---|---|---|---|---|
| dashboard, customers, policies (read) | yes | yes | yes | yes | yes |
| quote, renew, letters, upload | yes | yes | no | no | yes |
| bind, activate | yes | yes | no | no | no |
| endorse, cancel, reinstate, refund approve | yes | no | no | no | no |
| create/edit customer, add property | yes | no | no | no | yes |
| claims | yes | no | yes | no | no |
| billing, ledger | yes | no | no | yes | no |
| reinsurance | yes | yes | no | no | no |
| admin | yes | no | no | no | no |

Gating expressions: `SessionBean.isCanQuote/isCanUnderwrite/isCanClaims/isCanBilling/isAdmin` for flows and sections, and per button `isCanCustomerWrite` (ADMIN, AGENT), `isCanBind` (ADMIN, UNDERWRITER), `isCanPolicyAdmin` and `isCanRefundApprove` (ADMIN). `tools/qa/role-matrix.py` verifies that no button is shown to a role whose seeded permissions cannot perform it. Because hidden controls are not a security boundary, `SecurityIntegrationTest` calls the services directly with the wrong role.
