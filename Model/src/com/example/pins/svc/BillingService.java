package com.example.pins.svc;

import com.example.pins.rules.LedgerRules;
import com.example.pins.rules.Money;
import com.example.pins.rules.ValidationException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class BillingService {
    private final Db db; private final AuthService auth;
    public BillingService(Db db, AuthService auth) { this.db = db; this.auth = auth; }

    /** Records a payment. Overpayment is rejected; invoice flips to PAID when fully settled; the ledger is posted in the same transaction. */
    public long pay(final String token, final long invoiceId, final long amount) {
        Money.requirePositive(amount);
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                return applyPayment(c, uid, invoiceId, amount, "PAYMENT");
            }
        });
    }

    /** Shared by direct payments and installment payments. Caller owns the transaction. */
    static long applyPayment(Connection c, long uid, long invoiceId, long amount, String auditAction) throws SQLException {
        PreparedStatement ps = c.prepareStatement("SELECT amount_due,amount_paid FROM pins_invoice WHERE invoice_id=? FOR UPDATE");
        long due, paid;
        try {
            ps.setLong(1, invoiceId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) { throw new ValidationException("Invoice not found"); }
            due = rs.getLong(1); paid = rs.getLong(2);
        } finally { ps.close(); }
        if (paid + amount > due) { throw new ValidationException("Payment exceeds balance of " + Money.format(due - paid)); }
        long id = Db.nextId(c);
        PreparedStatement ins = c.prepareStatement("INSERT INTO pins_invoice_payment(pay_id,invoice_id,amount) VALUES (?,?,?)");
        try { ins.setLong(1, id); ins.setLong(2, invoiceId); ins.setLong(3, amount); ins.executeUpdate(); } finally { ins.close(); }
        PreparedStatement up = c.prepareStatement("UPDATE pins_invoice SET amount_paid=amount_paid+?, status=CASE WHEN amount_paid+?=amount_due THEN 'PAID' ELSE status END WHERE invoice_id=?");
        try { up.setLong(1, amount); up.setLong(2, amount); up.setLong(3, invoiceId); up.executeUpdate(); } finally { up.close(); }
        LedgerService.post(c, "INVOICE_PAYMENT", id, "payment on invoice " + invoiceId, LedgerRules.pair(LedgerRules.CASH, LedgerRules.RECEIVABLE, amount));
        AuditService.record(c, uid, "INVOICE", String.valueOf(invoiceId), auditAction, "OK", String.valueOf(amount));
        return id;
    }

    /** Pays one installment of a plan. Installments must be paid in order; the amount is fixed by the plan. */
    public long payInstallment(final String token, final long installmentId) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                long uid = auth.require(c, token, "BILLING_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT i.plan_id,i.seq_no,i.amount,i.paid_flag,p.invoice_id FROM pins_installment i JOIN pins_pay_plan p ON p.plan_id=i.plan_id WHERE i.inst_id=? FOR UPDATE OF i.paid_flag");
                long plan, seq, amount, invoice;
                try {
                    ps.setLong(1, installmentId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Installment not found"); }
                    if ("Y".equals(rs.getString(4))) { throw new ValidationException("Installment already paid"); }
                    plan = rs.getLong(1); seq = rs.getLong(2); amount = rs.getLong(3); invoice = rs.getLong(5);
                } finally { ps.close(); }
                PreparedStatement earlier = c.prepareStatement("SELECT COUNT(*) FROM pins_installment WHERE plan_id=? AND seq_no<? AND paid_flag='N'");
                try {
                    earlier.setLong(1, plan); earlier.setLong(2, seq);
                    ResultSet rs = earlier.executeQuery(); rs.next();
                    if (rs.getInt(1) > 0) { throw new ValidationException("Earlier installments must be paid first"); }
                } finally { earlier.close(); }
                long pay = applyPayment(c, uid, invoice, amount, "INSTALLMENT_PAYMENT");
                PreparedStatement up = c.prepareStatement("UPDATE pins_installment SET paid_flag='Y' WHERE inst_id=?");
                try { up.setLong(1, installmentId); up.executeUpdate(); } finally { up.close(); }
                return pay;
            }
        });
    }

    /** One invoice: {id, policy id, amount due, amount paid, status}. */
    public String[] find(final String token, final long invoiceId) {
        return db.inTx(new Db.Work<String[]>() {
            public String[] run(Connection c) throws SQLException {
                auth.require(c, token, "BILLING_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT invoice_id,policy_id,amount_due,amount_paid,status FROM pins_invoice WHERE invoice_id=?");
                try {
                    ps.setLong(1, invoiceId); ResultSet rs = ps.executeQuery();
                    if (!rs.next()) { throw new ValidationException("Invoice not found"); }
                    String[] row = new String[5]; for (int i = 0; i < 5; i++) { row[i] = rs.getString(i + 1); }
                    return row;
                } finally { ps.close(); }
            }
        });
    }

    /** Latest invoice id for a policy, or 0 when none exists. */
    public long invoiceForPolicy(final String token, final long policyId) {
        return db.inTx(new Db.Work<Long>() {
            public Long run(Connection c) throws SQLException {
                auth.require(c, token, "BILLING_WRITE");
                PreparedStatement ps = c.prepareStatement("SELECT NVL(MAX(invoice_id),0) FROM pins_invoice WHERE policy_id=?");
                try { ps.setLong(1, policyId); ResultSet rs = ps.executeQuery(); rs.next(); return rs.getLong(1); } finally { ps.close(); }
            }
        });
    }

    public List<String[]> invoices(final String token, final String status) {
        return db.inTx(new Db.Work<List<String[]>>() {
            public List<String[]> run(Connection c) throws SQLException {
                auth.require(c, token, "BILLING_WRITE");
                int max = auth.cfgInt(c, "search.max.rows", 200);
                PreparedStatement ps = c.prepareStatement("SELECT * FROM (SELECT invoice_id,policy_id,amount_due,amount_paid,TO_CHAR(due_date,'YYYY-MM-DD'),status FROM pins_invoice "
                    + "WHERE (? IS NULL OR status=?) ORDER BY invoice_id) WHERE ROWNUM <= ?");
                try {
                    String s = status == null || status.length() == 0 ? null : status;
                    ps.setString(1, s); ps.setString(2, s); ps.setInt(3, max);
                    ResultSet rs = ps.executeQuery();
                    List<String[]> out = new ArrayList<String[]>();
                    while (rs.next()) { String[] row = new String[6]; for (int i = 0; i < 6; i++) { row[i] = rs.getString(i + 1); } out.add(row); }
                    return out;
                } finally { ps.close(); }
            }
        });
    }
}
