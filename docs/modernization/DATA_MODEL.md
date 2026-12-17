# Data Model

Source: `db/01_schema.sql` (Oracle 11.2.0.3+/12.1 syntax; **never executed**). 30 tables, 1 sequence (`pins_seq`, start 100000, used for every generated id), no stored procedures, triggers, views or packages: all logic is in Java. Money columns are `NUMBER(15)` integer cents. Table `pins_marker` holds the label `PINS_DEMO_DATABASE_SYNTHETIC` that the seed, reset and provisioning tools check before they touch anything.

## Tables

| Group | Table | Key | Notable columns / constraints |
|---|---|---|---|
| Security | `pins_role` | role_code | |
| | `pins_permission` | (role_code, permission) | FK role |
| | `pins_user` | user_id | username UNIQUE; pw_salt, pw_hash, pw_iterations; failed_logins, locked_until; active_flag Y/N; FK role |
| | `pins_session` | token | FK user; created_at, last_seen, ended_at |
| Party | `pins_customer` | customer_id | customer_ref UNIQUE; unique index on (UPPER(full_name), dob) |
| | `pins_property` | property_id | FK customer; construction CHECK (WOOD, BRICK, CONCRETE, STEEL); replacement_value > 0; flood_zone Y/N; year_built 1700-2100 |
| Policy | `pins_policy` | policy_id | policy_no UNIQUE; FK customer, property; status CHECK (6 values); sum_insured > 0; deductible >= 0; premium >= 0; expiry > effective; version_no |
| | `pins_policy_event` | event_id | FK policy; event_type, detail |
| Claims | `pins_claim` | claim_id | claim_no UNIQUE; FK policy, adjuster(user); status CHECK (5); reserve_amt, paid_amt >= 0; fraud_flag |
| | `pins_claim_payment` | payment_id | FK claim, user; amount > 0 |
| | `pins_recovery` | recovery_id | FK claim; kind SUBROGATION/SALVAGE; received <= expected; status OPEN/CLOSED |
| Billing | `pins_invoice` | invoice_id | FK policy; amount_due > 0; amount_paid <= amount_due; status OPEN/PAID/OVERDUE |
| | `pins_invoice_payment` | pay_id | FK invoice; amount > 0 |
| | `pins_pay_plan` | plan_id | invoice_id UNIQUE (one plan per invoice); installments 2-12 |
| | `pins_installment` | inst_id | FK plan; UNIQUE (plan_id, seq_no); paid_flag |
| | `pins_refund` | refund_id | FK invoice, requested_by, decided_by; status REQUESTED/APPROVED/REJECTED |
| | `pins_commission` | commission_id | policy_id UNIQUE; FK agent(user); status ACCRUED/PAID |
| Reinsurance | `pins_treaty` | treaty_id | name UNIQUE; retention >= 0; cession_bp 1-10000; active_flag |
| | `pins_cession` | cession_id | UNIQUE (policy_id, treaty_id) |
| Ledger | `pins_ledger` | entry_id | journal_id; account CHECK (9 accounts); debit/credit >= 0 and exactly one side positive; ref_type, ref_id; indexes on journal and (ref_type, ref_id) |
| Workflow | `pins_task` | task_id | FK user, policy; done_flag |
| | `pins_notification` | notif_id | FK user; read_flag |
| | `pins_template`, `pins_correspondence` | code / corr_id | rendered text is stored, not regenerated |
| | `pins_document` | doc_id | BLOB `content`; FK policy; content_type |
| | `pins_moratorium` | moratorium_id | region_code; end >= start |
| Operations | `pins_config` | cfg_key | 8 keys seeded by the schema script (see below) |
| | `pins_job_run` | run_id | job_name, status, rows_affected, message |
| | `pins_audit` | audit_id | user_id (nullable for rejected anonymous calls), entity, entity_id, action, outcome, detail, at_ts; index (entity, entity_id) |
| Label | `pins_marker` | title | demo-database marker |

`pins_config` keys: `session.timeout.minutes`=30, `lockout.max.failures`=5, `lockout.minutes`=15, `search.max.rows`=200, `uw.referral.sum.insured`=50000000, `claim.pay.approval.limit`=2500000, `commission.bp`=1000, `refund.max.cents`=10000000.

## Relationships (foreign keys)

```
role 1-n permission, user         user 1-n session, claim(adjuster), commission(agent), refund, task, notification, claim_payment
customer 1-n property, policy     property 1-n policy             policy 1-n policy_event, claim, invoice, document, task, correspondence, cession, commission(1:1)
claim 1-n claim_payment, recovery invoice 1-n invoice_payment, refund; invoice 1-1 pay_plan 1-n installment
treaty 1-n cession                template 1-n correspondence
pins_ledger: no foreign keys; (ref_type, ref_id) is a soft reference to INVOICE, INVOICE_PAYMENT, CLAIM_PAYMENT, REFUND, COMMISSION, RECOVERY or CESSION rows
```

## Design observations a modernization team should weigh

* **Soft references.** The ledger and the audit trail point to business rows by (type, id) text/number pairs, not foreign keys. Deleting a business row would not fail because of the ledger.
* **Rules not in the database.** Status transitions, the 120% cap, refund approval, installment order and ledger balance are enforced only in Java (the schema's checks cover value domains, sign and uniqueness). Direct SQL writes bypass them.
* **Single-column ids from one sequence**, so ids are unique across tables but not meaningful. Tests must not (and do not) rely on specific id values.
* **Status as free `VARCHAR2` + CHECK**, mirrored by the Java enums `PolicyStatus` and `ClaimStatus`; adding a status needs both.
* **Money rounding.** All arithmetic is integer; rating, commission and cession round down. The `Money.format/parse` pair assumes two decimal places.
* **Time.** `SYSDATE`/`SYSTIMESTAMP` are database-server time; jobs and expiry use the server's date.
* **Documents** are stored as BLOBs (max 1 MB enforced in Java, not by the schema).
* **Seed data** (`db/02_seed.sql`, synthetic): 120 customers and properties, 160 policies, 60 claims with payments, invoices, 150 tasks, 60 notifications, 40 commissions, 20 recoveries, 2 treaties, 3 templates, 1 moratorium (region EX9), 60 audit rows, 12 users without passwords, and balanced opening ledger journals for the money that the seed rows represent. Counts are what the script is written to produce; the script was not run (`db/count-seed.sql` re-counts them after a real run).

## Object usage by layer

* Services read and write all tables above with parameterised JDBC (`Db.inTx`).
* The 26 ADF view objects read these tables only (custom SQL, no entity objects): see `Model/src/com/example/pins/model/views/*.xml`.
* `tools/qa/static-check.py` verifies that every `pins_*` table named in Java, view-object XML, the seed and the reset script exists in the schema, and that the reset script clears every table.
