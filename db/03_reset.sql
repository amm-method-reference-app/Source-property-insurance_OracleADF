-- Demo reset. Requires the demo marker and a typed phrase: sqlplus ... @03_reset.sql "DELETE PINS DEMO DATA"
SET SERVEROUTPUT ON
DEFINE phrase = '&1'
DECLARE
  v_marker NUMBER;
BEGIN
  SELECT COUNT(*) INTO v_marker FROM pins_marker WHERE title = 'PINS_DEMO_DATABASE_SYNTHETIC';
  IF v_marker <> 1 THEN RAISE_APPLICATION_ERROR(-20010, 'Refusing: not the labeled demo database'); END IF;
  IF '&phrase' <> 'DELETE PINS DEMO DATA' THEN RAISE_APPLICATION_ERROR(-20011, 'Refusing: typed phrase mismatch'); END IF;
  DELETE FROM pins_ledger; DELETE FROM pins_notification; DELETE FROM pins_correspondence; DELETE FROM pins_installment; DELETE FROM pins_pay_plan; DELETE FROM pins_refund; DELETE FROM pins_commission; DELETE FROM pins_recovery; DELETE FROM pins_cession; DELETE FROM pins_audit; DELETE FROM pins_job_run; DELETE FROM pins_task; DELETE FROM pins_document;
  DELETE FROM pins_invoice_payment; DELETE FROM pins_invoice; DELETE FROM pins_claim_payment; DELETE FROM pins_claim;
  DELETE FROM pins_policy_event; DELETE FROM pins_policy; DELETE FROM pins_property; DELETE FROM pins_customer;
  DELETE FROM pins_session; DELETE FROM pins_moratorium; DELETE FROM pins_template; DELETE FROM pins_treaty; DELETE FROM pins_user; DELETE FROM pins_permission; DELETE FROM pins_role; DELETE FROM pins_config;
  COMMIT;
  DBMS_OUTPUT.PUT_LINE('Demo data deleted. Re-run 02_seed.sql.');
END;
/


