-- PINS demo schema (synthetic training data only). Oracle Database 11.2.0.3+ / 12.1 syntax.
-- Money is stored as integer minor units (cents) in NUMBER(15).
CREATE TABLE pins_marker (title VARCHAR2(60) PRIMARY KEY, created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
INSERT INTO pins_marker(title) VALUES ('PINS_DEMO_DATABASE_SYNTHETIC');

CREATE TABLE pins_role (role_code VARCHAR2(20) PRIMARY KEY, description VARCHAR2(100) NOT NULL);
CREATE TABLE pins_permission (role_code VARCHAR2(20) NOT NULL REFERENCES pins_role, permission VARCHAR2(40) NOT NULL,
  CONSTRAINT pk_perm PRIMARY KEY (role_code, permission));
CREATE TABLE pins_user (
  user_id NUMBER(10) PRIMARY KEY, username VARCHAR2(30) NOT NULL UNIQUE, role_code VARCHAR2(20) NOT NULL REFERENCES pins_role,
  pw_salt VARCHAR2(64), pw_hash VARCHAR2(128), pw_iterations NUMBER(7) DEFAULT 10000 NOT NULL,
  failed_logins NUMBER(3) DEFAULT 0 NOT NULL, locked_until TIMESTAMP, active_flag CHAR(1) DEFAULT 'Y' NOT NULL CHECK (active_flag IN ('Y','N')));
CREATE TABLE pins_session (token VARCHAR2(64) PRIMARY KEY, user_id NUMBER(10) NOT NULL REFERENCES pins_user,
  created_at TIMESTAMP NOT NULL, last_seen TIMESTAMP NOT NULL, ended_at TIMESTAMP);

CREATE TABLE pins_customer (
  customer_id NUMBER(10) PRIMARY KEY, customer_ref VARCHAR2(16) NOT NULL UNIQUE, full_name VARCHAR2(80) NOT NULL,
  email VARCHAR2(80), phone VARCHAR2(20), dob DATE, created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE UNIQUE INDEX ux_cust_dup ON pins_customer (UPPER(full_name), dob);
CREATE TABLE pins_property (
  property_id NUMBER(10) PRIMARY KEY, customer_id NUMBER(10) NOT NULL REFERENCES pins_customer,
  address_line VARCHAR2(120) NOT NULL, city VARCHAR2(60) NOT NULL, region_code VARCHAR2(4) NOT NULL,
  year_built NUMBER(4) NOT NULL CHECK (year_built BETWEEN 1700 AND 2100),
  construction VARCHAR2(12) NOT NULL CHECK (construction IN ('WOOD','BRICK','CONCRETE','STEEL')),
  replacement_value NUMBER(15) NOT NULL CHECK (replacement_value > 0), flood_zone CHAR(1) DEFAULT 'N' NOT NULL CHECK (flood_zone IN ('Y','N')));
CREATE INDEX ix_prop_cust ON pins_property(customer_id);

CREATE TABLE pins_policy (
  policy_id NUMBER(10) PRIMARY KEY, policy_no VARCHAR2(16) NOT NULL UNIQUE, customer_id NUMBER(10) NOT NULL REFERENCES pins_customer,
  property_id NUMBER(10) NOT NULL REFERENCES pins_property,
  status VARCHAR2(12) NOT NULL CHECK (status IN ('QUOTE','REFERRED','BOUND','ACTIVE','CANCELLED','EXPIRED')),
  sum_insured NUMBER(15) NOT NULL CHECK (sum_insured > 0), deductible NUMBER(15) NOT NULL CHECK (deductible >= 0),
  premium NUMBER(15) NOT NULL CHECK (premium >= 0), effective_date DATE NOT NULL, expiry_date DATE NOT NULL,
  version_no NUMBER(6) DEFAULT 1 NOT NULL, created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_pol_dates CHECK (expiry_date > effective_date));
CREATE INDEX ix_pol_cust ON pins_policy(customer_id);
CREATE INDEX ix_pol_status ON pins_policy(status, expiry_date);
CREATE TABLE pins_policy_event (event_id NUMBER(12) PRIMARY KEY, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  event_type VARCHAR2(20) NOT NULL, detail VARCHAR2(200), event_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);

CREATE TABLE pins_claim (
  claim_id NUMBER(10) PRIMARY KEY, claim_no VARCHAR2(16) NOT NULL UNIQUE, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  loss_date DATE NOT NULL, description VARCHAR2(400) NOT NULL,
  status VARCHAR2(12) NOT NULL CHECK (status IN ('OPEN','INVESTIGATE','SETTLED','CLOSED','DENIED')),
  reserve_amt NUMBER(15) DEFAULT 0 NOT NULL CHECK (reserve_amt >= 0), paid_amt NUMBER(15) DEFAULT 0 NOT NULL CHECK (paid_amt >= 0),
  fraud_flag CHAR(1) DEFAULT 'N' NOT NULL CHECK (fraud_flag IN ('Y','N')), adjuster_id NUMBER(10) REFERENCES pins_user,
  created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE INDEX ix_claim_pol ON pins_claim(policy_id);
CREATE TABLE pins_claim_payment (payment_id NUMBER(12) PRIMARY KEY, claim_id NUMBER(10) NOT NULL REFERENCES pins_claim,
  amount NUMBER(15) NOT NULL CHECK (amount > 0), paid_by NUMBER(10) NOT NULL REFERENCES pins_user, paid_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);

CREATE TABLE pins_invoice (invoice_id NUMBER(10) PRIMARY KEY, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  amount_due NUMBER(15) NOT NULL CHECK (amount_due > 0), amount_paid NUMBER(15) DEFAULT 0 NOT NULL CHECK (amount_paid >= 0),
  due_date DATE NOT NULL, status VARCHAR2(8) NOT NULL CHECK (status IN ('OPEN','PAID','OVERDUE')),
  CONSTRAINT ck_inv_paid CHECK (amount_paid <= amount_due));
CREATE INDEX ix_inv_pol ON pins_invoice(policy_id);
CREATE TABLE pins_invoice_payment (pay_id NUMBER(12) PRIMARY KEY, invoice_id NUMBER(10) NOT NULL REFERENCES pins_invoice,
  amount NUMBER(15) NOT NULL CHECK (amount > 0), paid_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);

CREATE TABLE pins_task (task_id NUMBER(10) PRIMARY KEY, title VARCHAR2(120) NOT NULL, assigned_to NUMBER(10) REFERENCES pins_user,
  related_policy NUMBER(10) REFERENCES pins_policy, due_date DATE, done_flag CHAR(1) DEFAULT 'N' NOT NULL CHECK (done_flag IN ('Y','N')));
CREATE TABLE pins_document (doc_id NUMBER(10) PRIMARY KEY, policy_id NUMBER(10) REFERENCES pins_policy, file_name VARCHAR2(100) NOT NULL,
  content_type VARCHAR2(40) NOT NULL, content BLOB NOT NULL, uploaded_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE TABLE pins_config (cfg_key VARCHAR2(40) PRIMARY KEY, cfg_value VARCHAR2(200) NOT NULL);
CREATE TABLE pins_job_run (run_id NUMBER(10) PRIMARY KEY, job_name VARCHAR2(30) NOT NULL, started_at TIMESTAMP NOT NULL,
  finished_at TIMESTAMP, status VARCHAR2(10) NOT NULL, rows_affected NUMBER(8) DEFAULT 0 NOT NULL, message VARCHAR2(400));
CREATE TABLE pins_audit (audit_id NUMBER(12) PRIMARY KEY, user_id NUMBER(10), entity VARCHAR2(30) NOT NULL, entity_id VARCHAR2(30),
  action VARCHAR2(30) NOT NULL, outcome VARCHAR2(10) NOT NULL, detail VARCHAR2(300), at_ts TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE INDEX ix_audit_ent ON pins_audit(entity, entity_id);

CREATE SEQUENCE pins_seq START WITH 100000 CACHE 20;

-- Reinsurance, recoveries, commissions, refunds, payment plans, correspondence, notifications, moratoria
CREATE TABLE pins_treaty (treaty_id NUMBER(10) PRIMARY KEY, name VARCHAR2(60) NOT NULL UNIQUE,
  retention NUMBER(15) NOT NULL CHECK (retention >= 0), cession_bp NUMBER(5) NOT NULL CHECK (cession_bp BETWEEN 1 AND 10000),
  active_flag CHAR(1) DEFAULT 'Y' NOT NULL CHECK (active_flag IN ('Y','N')));
CREATE TABLE pins_cession (cession_id NUMBER(12) PRIMARY KEY, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  treaty_id NUMBER(10) NOT NULL REFERENCES pins_treaty, ceded_si NUMBER(15) NOT NULL, ceded_premium NUMBER(15) NOT NULL,
  created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL, CONSTRAINT uq_cession UNIQUE (policy_id, treaty_id));
CREATE TABLE pins_recovery (recovery_id NUMBER(12) PRIMARY KEY, claim_id NUMBER(10) NOT NULL REFERENCES pins_claim,
  kind VARCHAR2(12) NOT NULL CHECK (kind IN ('SUBROGATION','SALVAGE')), expected NUMBER(15) NOT NULL CHECK (expected > 0),
  received NUMBER(15) DEFAULT 0 NOT NULL CHECK (received >= 0), status VARCHAR2(8) DEFAULT 'OPEN' NOT NULL CHECK (status IN ('OPEN','CLOSED')),
  CONSTRAINT ck_rec_amt CHECK (received <= expected));
CREATE TABLE pins_commission (commission_id NUMBER(12) PRIMARY KEY, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  agent_id NUMBER(10) NOT NULL REFERENCES pins_user, amount NUMBER(15) NOT NULL CHECK (amount >= 0),
  status VARCHAR2(8) DEFAULT 'ACCRUED' NOT NULL CHECK (status IN ('ACCRUED','PAID')), CONSTRAINT uq_comm UNIQUE (policy_id));
CREATE TABLE pins_refund (refund_id NUMBER(12) PRIMARY KEY, invoice_id NUMBER(10) NOT NULL REFERENCES pins_invoice,
  amount NUMBER(15) NOT NULL CHECK (amount > 0), reason VARCHAR2(200) NOT NULL,
  status VARCHAR2(10) DEFAULT 'REQUESTED' NOT NULL CHECK (status IN ('REQUESTED','APPROVED','REJECTED')),
  requested_by NUMBER(10) NOT NULL REFERENCES pins_user, decided_by NUMBER(10) REFERENCES pins_user);
CREATE TABLE pins_pay_plan (plan_id NUMBER(10) PRIMARY KEY, invoice_id NUMBER(10) NOT NULL UNIQUE REFERENCES pins_invoice,
  installments NUMBER(2) NOT NULL CHECK (installments BETWEEN 2 AND 12));
CREATE TABLE pins_installment (inst_id NUMBER(12) PRIMARY KEY, plan_id NUMBER(10) NOT NULL REFERENCES pins_pay_plan,
  seq_no NUMBER(2) NOT NULL, amount NUMBER(15) NOT NULL CHECK (amount > 0), due_date DATE NOT NULL,
  paid_flag CHAR(1) DEFAULT 'N' NOT NULL CHECK (paid_flag IN ('Y','N')), CONSTRAINT uq_inst UNIQUE (plan_id, seq_no));
CREATE TABLE pins_template (template_code VARCHAR2(20) PRIMARY KEY, subject VARCHAR2(100) NOT NULL, body VARCHAR2(1000) NOT NULL);
CREATE TABLE pins_correspondence (corr_id NUMBER(12) PRIMARY KEY, policy_id NUMBER(10) NOT NULL REFERENCES pins_policy,
  template_code VARCHAR2(20) NOT NULL REFERENCES pins_template, rendered VARCHAR2(2000) NOT NULL, created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE TABLE pins_notification (notif_id NUMBER(12) PRIMARY KEY, user_id NUMBER(10) NOT NULL REFERENCES pins_user,
  message VARCHAR2(300) NOT NULL, read_flag CHAR(1) DEFAULT 'N' NOT NULL CHECK (read_flag IN ('Y','N')), created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL);
CREATE INDEX ix_notif_user ON pins_notification(user_id, read_flag);
CREATE TABLE pins_moratorium (moratorium_id NUMBER(10) PRIMARY KEY, region_code VARCHAR2(4) NOT NULL, start_date DATE NOT NULL,
  end_date DATE NOT NULL, reason VARCHAR2(200) NOT NULL, CONSTRAINT ck_mor CHECK (end_date >= start_date));

-- Double-entry ledger (every journal must balance; enforced in LedgerService and checked by the LEDGER_CHECK job)
CREATE TABLE pins_ledger (entry_id NUMBER(12) PRIMARY KEY, journal_id NUMBER(12) NOT NULL,
  account VARCHAR2(30) NOT NULL CHECK (account IN ('CASH','PREMIUM_RECEIVABLE','PREMIUM_REVENUE','CLAIMS_PAID','RECOVERIES','COMMISSION_EXPENSE','COMMISSION_PAYABLE','CEDED_PREMIUM_EXPENSE','REINSURANCE_PAYABLE')),
  debit NUMBER(15) DEFAULT 0 NOT NULL CHECK (debit >= 0), credit NUMBER(15) DEFAULT 0 NOT NULL CHECK (credit >= 0),
  ref_type VARCHAR2(20) NOT NULL, ref_id NUMBER(12) NOT NULL, memo VARCHAR2(200),
  posted_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT ck_ledger_one_side CHECK ((debit = 0 AND credit > 0) OR (credit = 0 AND debit > 0)));
CREATE INDEX ix_ledger_journal ON pins_ledger(journal_id);
CREATE INDEX ix_ledger_ref ON pins_ledger(ref_type, ref_id);
