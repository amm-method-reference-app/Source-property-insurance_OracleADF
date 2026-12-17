SELECT 'customers' t, COUNT(*) n FROM pins_customer UNION ALL SELECT 'policies', COUNT(*) FROM pins_policy
UNION ALL SELECT 'users', COUNT(*) FROM pins_user
UNION ALL SELECT 'operational', (SELECT COUNT(*) FROM pins_claim) + (SELECT COUNT(*) FROM pins_invoice) + (SELECT COUNT(*) FROM pins_task)
  + (SELECT COUNT(*) FROM pins_policy_event) + (SELECT COUNT(*) FROM pins_claim_payment) + (SELECT COUNT(*) FROM pins_audit)
  + (SELECT COUNT(*) FROM pins_notification) + (SELECT COUNT(*) FROM pins_commission) + (SELECT COUNT(*) FROM pins_recovery) FROM dual;
