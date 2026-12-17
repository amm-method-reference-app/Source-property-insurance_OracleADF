# Business Rules

Every rule below was read from the named source file. "Test" names the JUnit class that exercises it; **no test has been executed** (see TEST_COVERAGE.md). Money is integer cents unless stated.

## 1. Identity and access (`AuthService`, `PasswordHasher`, `Db`)

| # | Rule | Source | Test |
|---|---|---|---|
| A1 | Login verifies PBKDF2WithHmacSHA1 (10,000 it., 256-bit) against the stored per-user salt. Unknown user and wrong password give the same message "Login failed". | `AuthService.login` | SecurityIntegrationTest |
| A2 | After `lockout.max.failures` (5) consecutive failures the account is locked for `lockout.minutes` (15); the correct password is refused while locked. An administrator password reset clears the counter and the lock. | `AuthService.login/setPassword` | SecurityIntegrationTest |
| A3 | Inactive users cannot log in and existing sessions stop working. | `AuthService.login/require` | SecurityIntegrationTest |
| A4 | A session expires after `session.timeout.minutes` (30) idle; every authorised call refreshes `last_seen`. Logout ends the session. | `AuthService.require/logout` | SecurityIntegrationTest |
| A5 | New passwords: at least 10 characters with a letter and a digit. Changing your own password needs the current one. | `PasswordHasher.requireStrong`, `changePassword` | RulesTest, SecurityIntegrationTest |
| A6 | An administrator cannot deactivate their own account. | `AdminService.setUserActive` | SecurityIntegrationTest |
| A7 | User names: `[a-z][a-z0-9_]{2,29}`, unique; role must exist. | `AdminService.createUser` | SecurityIntegrationTest |
| A8 | Every service operation requires a named permission; denial raises `AccessDeniedException`, is rolled back and audited without secrets. | all `svc` | SecurityIntegrationTest |

Role -> permission seed (`db/02_seed.sql`): ADMIN has every permission (including `UW_ADMIN`, `REFUND_APPROVE`, `LEDGER_VIEW`, `AUDIT_VIEW`, `JOB_RUN`, `ADMIN`); UNDERWRITER: `POLICY_QUOTE, POLICY_BIND, UW_DECIDE, UW_ADMIN, REPORT`; ADJUSTER: `CLAIM_WRITE, CLAIM_PAY, REPORT`; BILLING: `BILLING_WRITE, REPORT, LEDGER_VIEW`; AGENT: `CUSTOMER_WRITE, POLICY_QUOTE`; `CUSTOMER_READ` for all roles.

## 2. Customers and properties (`CustomerService`, `Validators`)

| # | Rule | Source | Test |
|---|---|---|---|
| C1 | Name required (<= 80). Date of birth may not be in the future. | `CustomerService.create` | WorkflowIntegrationTest, RulesTest |
| C2 | Duplicate = same name (case-insensitive) and same date of birth; also enforced by unique index `ux_cust_dup`. | `CustomerService.create`, schema | WorkflowIntegrationTest |
| C3 | Property: address/city required, region <= 4 chars, replacement value > 0, construction in WOOD/BRICK/CONCRETE/STEEL, year built 1700-2100 (DB check) and not in the future (rating). | `addProperty`, schema | RulesTest |
| C4 | Searches are bounded by `search.max.rows` (200). | `CustomerService.search`, `AuthService.searchLimit` | - (Not run) |

## 3. Policy lifecycle (`PolicyStatus`, `PolicyService`)

State transitions (`PolicyStatus.requireTransition`; anything else raises "Illegal policy status change X -> Y"):

| From | Allowed to |
|---|---|
| QUOTE | REFERRED, BOUND, CANCELLED |
| REFERRED | QUOTE (referral approved), CANCELLED (declined) |
| BOUND | ACTIVE, CANCELLED |
| ACTIVE | CANCELLED, EXPIRED |
| CANCELLED | ACTIVE (reinstatement) |
| EXPIRED | none (terminal; renewal creates a new QUOTE) |

| # | Rule | Source | Test |
|---|---|---|---|
| P1 | Quote term is 12 months from the effective date. | `PolicyService.quote` | WorkflowIntegrationTest |
| P2 | New business is refused when the property's region has a moratorium covering the effective date. | `quote`, `FinanceRules.inMoratorium` | WorkflowIntegrationTest, FinanceRulesTest |
| P3 | Sum insured may not exceed 120% of the property's replacement value (quote and endorsement). | `quote`, `endorse` | WorkflowIntegrationTest |
| P4 | Premium and referral come from `RatingEngine.rate` (section 4). A referral creates a task and notifies underwriters; the policy is REFERRED and cannot be bound. | `quote`, `RatingEngine` | RulesTest, WorkflowIntegrationTest |
| P5 | Only `UW_DECIDE` may decide a referral: approve -> QUOTE, decline -> CANCELLED. | `decideReferral` | WorkflowIntegrationTest |
| P6 | Bind (QUOTE -> BOUND) creates one invoice for the premium due in 30 days (when premium > 0) and posts it to the ledger. Activate needs `POLICY_BIND`; cancel/reinstate/endorse need `POLICY_ADMIN`; renew needs `POLICY_QUOTE`; cancel and reinstate need a reason. | `bind`, `transition` | WorkflowIntegrationTest, StatusRulesTest |
| P7 | Only ACTIVE policies can be endorsed (sum insured re-rated, `version_no` +1). Only ACTIVE or EXPIRED policies can be renewed (new QUOTE, term +12 months). | `endorse`, `renew` | WorkflowIntegrationTest |
| P8 | Status changes lock the row (`FOR UPDATE`) and write a `pins_policy_event`. | `lockStatus`, `setStatus` | - (Not run) |

## 4. Rating (`RatingEngine`) - premium = SI x 0.35% x construction x age x deductible credit x flood

| Factor | Values |
|---|---|
| Base rate | 35 basis points of sum insured |
| Construction | WOOD 130%, BRICK 100%, CONCRETE 90%, STEEL 85%; anything else is rejected |
| Age (current year - year built) | <= 10: 90%; 11-40: 100%; 41-70: 115%; > 70: 135%; future year rejected |
| Deductible credit (deductible / SI) | >= 2%: 90%; >= 1%: 95%; else 100%; deductible must be 0 <= d < SI |
| Flood zone | x 125% |
| Referral | SI >= `uw.referral.sum.insured` (50,000,000 = 500,000.00), **or** flood zone and age factor 135% |

Each factor is applied with integer division in the order above (rounding down at each step). Test: `RulesTest`.

## 5. Claims (`ClaimStatus`, `ClaimService`, `Validators.checkClaimPayment`)

| From | Allowed to |
|---|---|
| OPEN | INVESTIGATE, SETTLED, DENIED |
| INVESTIGATE | SETTLED, DENIED |
| SETTLED | CLOSED |
| DENIED | CLOSED |
| CLOSED | none |

| # | Rule | Source | Test |
|---|---|---|---|
| L1 | First notice of loss only on an ACTIVE policy; loss date inside the policy term and not in the future; description required (<= 400). | `ClaimService.fnol`, `Validators.requireLossWithinTerm` | WorkflowIntegrationTest |
| L2 | Reserve may not be negative; reserve can only be set while OPEN/INVESTIGATE; setting a reserve on an OPEN claim moves it to INVESTIGATE. | `setReserve` | WorkflowIntegrationTest |
| L3 | Payment must be > 0, <= outstanding reserve, and payable status (OPEN, INVESTIGATE or SETTLED). Reserve decreases and paid increases by the amount. | `pay`, `ClaimStatus.isPayable` | WorkflowIntegrationTest, RulesTest |
| L4 | A payment above `claim.pay.approval.limit` (2,500,000) needs the ADMIN role in addition to `CLAIM_PAY`. | `Validators.checkClaimPayment` | WorkflowIntegrationTest |
| L5 | Settle/deny/close follow the table above; DENIED and CLOSED set the reserve to 0. | `finalise` | WorkflowIntegrationTest, StatusRulesTest |
| L6 | Assignee must be an active ADJUSTER. | `assign` | WorkflowIntegrationTest |
| L7 | Fraud flag can be set manually; job FRAUD_SCAN flags a claim whose policy has more than 2 claims or whose paid amount exceeds 80% of the sum insured. | `flagFraud`, `JobService` | WorkflowIntegrationTest (job runs) |
| L8 | Recovery kind is SUBROGATION or SALVAGE; expected > 0; each receipt > 0 and cumulative receipts <= expected; the recovery closes when received = expected. | `FinanceService.openRecovery/receiveRecovery`, `FinanceRules.checkRecoveryReceipt` | WorkflowIntegrationTest, FinanceRulesTest |

## 6. Billing, refunds, plans, commissions, reinsurance (`BillingService`, `FinanceService`, `FinanceRules`)

| # | Rule | Source | Test |
|---|---|---|---|
| B1 | Invoice payment must be > 0 and <= outstanding balance; invoice becomes PAID when fully paid. | `BillingService.applyPayment` | WorkflowIntegrationTest |
| B2 | Refund: amount > 0, <= paid less earlier non-rejected refunds, <= `refund.max.cents` (10,000,000). | `FinanceRules.checkRefund` | FinanceRulesTest, WorkflowIntegrationTest |
| B3 | Four-eyes: a refund is approved or rejected only by a user with `REFUND_APPROVE` **other than the requester**; a decided refund cannot be decided again. Approval reduces the invoice's paid amount and reopens a PAID invoice. | `FinanceService.decideRefund` | WorkflowIntegrationTest |
| B4 | Payment plan: 2-12 installments summing exactly to the balance (remainder cents go to the first installments); one plan per invoice; installments paid strictly in sequence. | `FinanceRules.splitInstallments`, `createPlan`, `payInstallment` | FinanceRulesTest, WorkflowIntegrationTest |
| B5 | Commission = `commission.bp` (1000 = 10%) of premium, once per ACTIVE policy (unique constraint); re-running accrues nothing new. Mark-paid moves it from payable to cash. | `accrueCommissions`, `markCommissionPaid` | WorkflowIntegrationTest |
| B6 | Cession: policy must be BOUND or ACTIVE, treaty active; ceded SI = excess over retention x treaty share (bp); ceded premium pro rata; nothing to cede when SI <= retention; one cession per policy and treaty. | `FinanceRules.cede`, `cedePolicy` | FinanceRulesTest, WorkflowIntegrationTest |
| B7 | Letter templates use `{{key}}` placeholders; an unknown placeholder is an error. | `FinanceRules.render`, `AdminService.generateLetter` | FinanceRulesTest, WorkflowIntegrationTest |

## 7. Ledger (`LedgerRules`, `LedgerService`)

Accounts: CASH, PREMIUM_RECEIVABLE, PREMIUM_REVENUE, CLAIMS_PAID, RECOVERIES, COMMISSION_EXPENSE, COMMISSION_PAYABLE, CEDED_PREMIUM_EXPENSE, REINSURANCE_PAYABLE (database check constraint). Every journal has >= 2 lines, each line one-sided and positive, and total debits = total credits (`requireBalanced`, also checked by `LEDGER_CHECK`). Journals are posted **inside** the business transaction, so a rollback removes them.

| Business event | Debit | Credit |
|---|---|---|
| Bind policy (invoice) | PREMIUM_RECEIVABLE | PREMIUM_REVENUE |
| Invoice / installment payment | CASH | PREMIUM_RECEIVABLE |
| Claim payment | CLAIMS_PAID | CASH |
| Refund approved | PREMIUM_REVENUE | CASH |
| Recovery received | CASH | RECOVERIES |
| Commission accrued | COMMISSION_EXPENSE | COMMISSION_PAYABLE |
| Commission paid | COMMISSION_PAYABLE | CASH |
| Cession | CEDED_PREMIUM_EXPENSE | REINSURANCE_PAYABLE |

Natural balance (trial balance column): assets/expenses = debit - credit; others = credit - debit (`LedgerRules.naturalBalance`). Tests: `LedgerRulesTest`, `WorkflowIntegrationTest`.

## 8. Documents, reports, audit

* Upload: file name `[A-Za-z0-9._ -]+`, no path separators or `..`; type `text/plain` or `application/pdf` only; 1 byte to 1 MB (`DocumentService.upload`, `Validators.safeFileName`). Download and listing need `CUSTOMER_READ`; a download is audited (DOCUMENT/VIEW).
* CSV: RFC-4180 quoting; cells starting with `=`, `+`, `-` or `@` are prefixed with `'` (formula-injection guard); an empty result still returns headers plus a note (`Validators.csv`, `ReportService`). Reports need `REPORT`.
* Audit: every successful write records user, entity, id, action, outcome `OK`; rejected/denied calls record `REQUEST` with outcome; no passwords or tokens are written. Search needs `AUDIT_VIEW` and is bounded.

## 9. Scheduled jobs (`JobService`; each run logs to `pins_job_run`, a failure logs the error and leaves data unchanged)

| Job | Effect |
|---|---|
| EXPIRE_POLICIES | ACTIVE policies whose expiry date has passed -> EXPIRED (`version_no` +1) |
| MARK_OVERDUE | OPEN invoices past due date -> OVERDUE |
| RENEWAL_QUOTES | creates a "Renewal due for <policy>" task for ACTIVE policies expiring within 45 days (once while a task is open) |
| FRAUD_SCAN | sets fraud flag per L7 |
| RESERVE_SWEEP | sets reserve to 0 on CLOSED/DENIED claims that still show a reserve |
| LEDGER_CHECK | fails (and logs) if any journal is unbalanced or total debits differ from total credits |

Triggered from the Administration flow (`JOB_RUN`), by `JobSchedulerListener` (interval from system property) or by `tools.JobRunner`.
