-- Synthetic seed. Refuses non-demo databases and non-empty targets. Run as the demo schema owner via SQL*Plus.
-- Passwords are NOT seeded: run scripts/provision-users (tools.ProvisionUsers) to set hashed demo passwords.
SET SERVEROUTPUT ON
DECLARE
  v_marker NUMBER; v_cust NUMBER; v_host VARCHAR2(200);
  TYPE t_names IS VARRAY(10) OF VARCHAR2(20);
  fn t_names := t_names('Alder','Birch','Cedar','Dune','Ember','Fjord','Grove','Haze','Iris','Juno');
  ln t_names := t_names('Ames','Brook','Crane','Dale','Eld','Finch','Glen','Hart','Ives','Kent');
  pid NUMBER; cid NUMBER; prid NUMBER; cl NUMBER; inv NUMBER;
  stat VARCHAR2(12); sumi NUMBER; prem NUMBER;
BEGIN
  SELECT COUNT(*) INTO v_marker FROM pins_marker WHERE title = 'PINS_DEMO_DATABASE_SYNTHETIC';
  IF v_marker <> 1 THEN RAISE_APPLICATION_ERROR(-20001, 'Refusing: demo marker missing'); END IF;
  v_host := SYS_CONTEXT('USERENV','SERVER_HOST');
  DBMS_OUTPUT.PUT_LINE('Seeding on host ' || v_host || ' (confirm this is a local demo database)');
  SELECT COUNT(*) INTO v_cust FROM pins_customer;
  IF v_cust > 0 THEN RAISE_APPLICATION_ERROR(-20002, 'Refusing: seed target already holds data'); END IF;

  INSERT INTO pins_role VALUES ('ADMIN','Administrator'); INSERT INTO pins_role VALUES ('UNDERWRITER','Underwriter');
  INSERT INTO pins_role VALUES ('ADJUSTER','Claims adjuster'); INSERT INTO pins_role VALUES ('BILLING','Billing clerk');
  INSERT INTO pins_role VALUES ('AGENT','Agent / service');
  FOR r IN (SELECT 'ADMIN' rc, p FROM (SELECT 'CUSTOMER_WRITE' p FROM dual UNION ALL SELECT 'POLICY_QUOTE' FROM dual UNION ALL SELECT 'POLICY_BIND' FROM dual
     UNION ALL SELECT 'POLICY_ADMIN' FROM dual UNION ALL SELECT 'UW_DECIDE' FROM dual UNION ALL SELECT 'CLAIM_WRITE' FROM dual UNION ALL SELECT 'CLAIM_PAY' FROM dual
     UNION ALL SELECT 'BILLING_WRITE' FROM dual UNION ALL SELECT 'REPORT' FROM dual UNION ALL SELECT 'ADMIN' FROM dual UNION ALL SELECT 'JOB_RUN' FROM dual UNION ALL SELECT 'AUDIT_VIEW' FROM dual UNION ALL SELECT 'UW_ADMIN' FROM dual UNION ALL SELECT 'REFUND_APPROVE' FROM dual UNION ALL SELECT 'LEDGER_VIEW' FROM dual)) LOOP
    INSERT INTO pins_permission VALUES (r.rc, r.p);
  END LOOP;
  INSERT INTO pins_permission SELECT r.role_code, 'CUSTOMER_READ' FROM pins_role r;
  INSERT INTO pins_permission SELECT 'UNDERWRITER', p FROM (SELECT 'POLICY_QUOTE' p FROM dual UNION ALL SELECT 'POLICY_BIND' FROM dual UNION ALL SELECT 'UW_DECIDE' FROM dual UNION ALL SELECT 'UW_ADMIN' FROM dual UNION ALL SELECT 'REPORT' FROM dual);
  INSERT INTO pins_permission SELECT 'ADJUSTER', p FROM (SELECT 'CLAIM_WRITE' p FROM dual UNION ALL SELECT 'CLAIM_PAY' FROM dual UNION ALL SELECT 'REPORT' FROM dual);
  INSERT INTO pins_permission SELECT 'BILLING', p FROM (SELECT 'BILLING_WRITE' p FROM dual UNION ALL SELECT 'REPORT' FROM dual UNION ALL SELECT 'LEDGER_VIEW' FROM dual);
  INSERT INTO pins_permission SELECT 'AGENT', p FROM (SELECT 'CUSTOMER_WRITE' p FROM dual UNION ALL SELECT 'POLICY_QUOTE' FROM dual);

  FOR i IN 1..12 LOOP
    INSERT INTO pins_user(user_id, username, role_code) VALUES (i, 'demo' || LPAD(i,2,'0'),
      CASE MOD(i,5) WHEN 0 THEN 'ADMIN' WHEN 1 THEN 'AGENT' WHEN 2 THEN 'UNDERWRITER' WHEN 3 THEN 'ADJUSTER' ELSE 'BILLING' END);
  END LOOP;

  INSERT INTO pins_config VALUES ('session.timeout.minutes','30'); INSERT INTO pins_config VALUES ('lockout.max.failures','5');
  INSERT INTO pins_config VALUES ('lockout.minutes','15'); INSERT INTO pins_config VALUES ('search.max.rows','200');
  INSERT INTO pins_config VALUES ('uw.referral.sum.insured','50000000'); INSERT INTO pins_config VALUES ('claim.pay.approval.limit','2500000');

  FOR i IN 1..120 LOOP
    INSERT INTO pins_customer(customer_id, customer_ref, full_name, email, phone, dob)
    VALUES (i, 'CUST' || LPAD(i,6,'0'), fn(MOD(i,10)+1) || ' ' || ln(MOD(TRUNC(i/10),10)+1) || ' #' || i,
            'cust' || i || '@example.invalid', '555-01' || LPAD(MOD(i,100),2,'0'), DATE '1960-01-01' + i * 97);
    INSERT INTO pins_property(property_id, customer_id, address_line, city, region_code, year_built, construction, replacement_value, flood_zone)
    VALUES (i, i, i || ' Synthetic Lane', 'Exampleton', 'EX' || MOD(i,3), 1950 + MOD(i,70),
            CASE MOD(i,4) WHEN 0 THEN 'WOOD' WHEN 1 THEN 'BRICK' WHEN 2 THEN 'CONCRETE' ELSE 'STEEL' END,
            (15000000 + MOD(i,25) * 2000000), CASE WHEN MOD(i,9)=0 THEN 'Y' ELSE 'N' END);
  END LOOP;

  FOR i IN 1..160 LOOP
    cid := MOD(i-1,120) + 1;
    sumi := 15000000 + MOD(cid,25) * 2000000;
    prem := ROUND(sumi * 0.0035);
    stat := CASE WHEN i <= 120 THEN 'ACTIVE' WHEN i <= 130 THEN 'QUOTE' WHEN i <= 140 THEN 'REFERRED' WHEN i <= 150 THEN 'CANCELLED' ELSE 'EXPIRED' END;
    INSERT INTO pins_policy(policy_id, policy_no, customer_id, property_id, status, sum_insured, deductible, premium, effective_date, expiry_date)
    VALUES (i, 'POL' || LPAD(i,7,'0'), cid, cid, stat, sumi, 100000, prem,
            CASE WHEN stat='EXPIRED' THEN TRUNC(SYSDATE) - 400 ELSE TRUNC(SYSDATE) - MOD(i,300) END,
            CASE WHEN stat='EXPIRED' THEN TRUNC(SYSDATE) - 35 ELSE TRUNC(SYSDATE) - MOD(i,300) + 365 END);
    INSERT INTO pins_policy_event VALUES (i, i, 'CREATED', 'seed', SYSTIMESTAMP);
    IF stat = 'ACTIVE' THEN
      INSERT INTO pins_invoice(invoice_id, policy_id, amount_due, amount_paid, due_date, status)
      VALUES (i, i, prem, CASE WHEN MOD(i,3)=0 THEN prem ELSE 0 END, TRUNC(SYSDATE) + MOD(i,40) - 20, CASE WHEN MOD(i,3)=0 THEN 'PAID' ELSE 'OPEN' END);
      IF MOD(i,3)=0 THEN INSERT INTO pins_invoice_payment VALUES (i, i, prem, SYSTIMESTAMP); END IF;
    END IF;
  END LOOP;

  FOR i IN 1..60 LOOP
    INSERT INTO pins_claim(claim_id, claim_no, policy_id, loss_date, description, status, reserve_amt, paid_amt, fraud_flag, adjuster_id)
    VALUES (i, 'CLM' || LPAD(i,7,'0'), i, TRUNC(SYSDATE) - MOD(i,60) - 1, 'Synthetic loss event ' || i,
            CASE WHEN MOD(i,6)=0 THEN 'CLOSED' WHEN MOD(i,6)=1 THEN 'INVESTIGATE' ELSE 'OPEN' END,
            CASE WHEN MOD(i,6)=0 THEN 0 ELSE 500000 + i * 10000 END, CASE WHEN MOD(i,6)=0 THEN 300000 ELSE 0 END,
            CASE WHEN MOD(i,17)=0 THEN 'Y' ELSE 'N' END, 3 + MOD(i,2) * 5);
    IF MOD(i,6)=0 THEN INSERT INTO pins_claim_payment VALUES (i, i, 300000, 3, SYSTIMESTAMP); END IF;
  END LOOP;

  FOR i IN 1..150 LOOP
    INSERT INTO pins_task VALUES (i, 'Follow up item ' || i, MOD(i,12)+1, MOD(i,150)+1, TRUNC(SYSDATE) + MOD(i,30), CASE WHEN MOD(i,5)=0 THEN 'Y' ELSE 'N' END);
  END LOOP;
  FOR i IN 1..60 LOOP
    INSERT INTO pins_audit(audit_id, user_id, entity, entity_id, action, outcome, detail) VALUES (i, 1, 'SEED', TO_CHAR(i), 'SEED', 'OK', 'synthetic seed row');
  END LOOP;
  INSERT INTO pins_config VALUES ('commission.bp','1000'); INSERT INTO pins_config VALUES ('refund.max.cents','10000000');
  INSERT INTO pins_treaty VALUES (1,'Quota-share A',20000000,5000,'Y');
  INSERT INTO pins_treaty VALUES (2,'Surplus B',35000000,8000,'Y');
  INSERT INTO pins_template VALUES ('RENEWAL','Your renewal','Dear {{customer}}, policy {{policy_no}} renews with premium {{premium}}.');
  INSERT INTO pins_template VALUES ('CANCEL','Cancellation notice','Dear {{customer}}, policy {{policy_no}} has been cancelled.');
  INSERT INTO pins_template VALUES ('WELCOME','Welcome','Dear {{customer}}, policy {{policy_no}} is now in force.');
  INSERT INTO pins_moratorium VALUES (1,'EX9',DATE '2020-01-01',DATE '2020-12-31','Historic synthetic wildfire moratorium');
  FOR i IN 1..60 LOOP
    INSERT INTO pins_notification VALUES (i, MOD(i,12)+1, 'Synthetic notification ' || i, CASE WHEN MOD(i,4)=0 THEN 'Y' ELSE 'N' END, SYSTIMESTAMP);
  END LOOP;
  FOR i IN 1..40 LOOP
    INSERT INTO pins_commission VALUES (i, i, 1 + MOD(i,2)*5, ROUND((SELECT premium FROM pins_policy WHERE policy_id=i) * 0.10), CASE WHEN MOD(i,3)=0 THEN 'PAID' ELSE 'ACCRUED' END);
  END LOOP;
  FOR i IN 1..20 LOOP
    INSERT INTO pins_recovery VALUES (i, i, CASE WHEN MOD(i,2)=0 THEN 'SUBROGATION' ELSE 'SALVAGE' END, 400000, CASE WHEN MOD(i,5)=0 THEN 100000 ELSE 0 END, 'OPEN');
  END LOOP;
  -- opening ledger: every journal is a balanced pair so total debits equal total credits from the first day
  FOR r IN (SELECT invoice_id, amount_due, amount_paid FROM pins_invoice) LOOP
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 500000+r.invoice_id, 'PREMIUM_RECEIVABLE', r.amount_due, 0, 'INVOICE', r.invoice_id, 'seed: premium billed');
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 500000+r.invoice_id, 'PREMIUM_REVENUE', 0, r.amount_due, 'INVOICE', r.invoice_id, 'seed: premium billed');
    IF r.amount_paid > 0 THEN
      INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 600000+r.invoice_id, 'CASH', r.amount_paid, 0, 'INVOICE_PAYMENT', r.invoice_id, 'seed: premium received');
      INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 600000+r.invoice_id, 'PREMIUM_RECEIVABLE', 0, r.amount_paid, 'INVOICE_PAYMENT', r.invoice_id, 'seed: premium received');
    END IF;
  END LOOP;
  FOR r IN (SELECT payment_id, amount FROM pins_claim_payment) LOOP
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 700000+r.payment_id, 'CLAIMS_PAID', r.amount, 0, 'CLAIM_PAYMENT', r.payment_id, 'seed: claim payment');
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 700000+r.payment_id, 'CASH', 0, r.amount, 'CLAIM_PAYMENT', r.payment_id, 'seed: claim payment');
  END LOOP;
  FOR r IN (SELECT commission_id, amount, status FROM pins_commission WHERE amount > 0) LOOP
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 800000+r.commission_id, 'COMMISSION_EXPENSE', r.amount, 0, 'COMMISSION', r.commission_id, 'seed: commission accrued');
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 800000+r.commission_id, 'COMMISSION_PAYABLE', 0, r.amount, 'COMMISSION', r.commission_id, 'seed: commission accrued');
    IF r.status = 'PAID' THEN
      INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 850000+r.commission_id, 'COMMISSION_PAYABLE', r.amount, 0, 'COMMISSION', r.commission_id, 'seed: commission paid');
      INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 850000+r.commission_id, 'CASH', 0, r.amount, 'COMMISSION', r.commission_id, 'seed: commission paid');
    END IF;
  END LOOP;
  FOR r IN (SELECT recovery_id, received FROM pins_recovery WHERE received > 0) LOOP
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 900000+r.recovery_id, 'CASH', r.received, 0, 'RECOVERY', r.recovery_id, 'seed: recovery received');
    INSERT INTO pins_ledger(entry_id,journal_id,account,debit,credit,ref_type,ref_id,memo) VALUES (pins_seq.NEXTVAL, 900000+r.recovery_id, 'RECOVERIES', 0, r.received, 'RECOVERY', r.recovery_id, 'seed: recovery received');
  END LOOP;  COMMIT;
  DBMS_OUTPUT.PUT_LINE('Seed complete. Run scripts\count-seed.sql to read the actual counts.');
END;
/



