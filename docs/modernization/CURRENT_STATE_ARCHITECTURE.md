# Current-State Architecture

Application: **PINS**, a synthetic property-insurance back-office, built the way an Oracle ADF 12.1.3 application of 2014-2015 was built.
Status of everything below: **source-complete, never compiled, never deployed, never run** (no JDK, JDeveloper, WebLogic or Oracle Database was available). Statements describe what the source says, not what a running system was observed to do.

## 1. Target platform (from the supplied Oracle certification matrix, not independently re-verified)

| Item | Value in source |
|---|---|
| Application server | Oracle WebLogic Server 12.1.3 with ADF runtime 12.1.3 |
| Java | Source/target level 1.7 (Java 7 syntax: no lambdas, no streams, no `java.time`); JDK 1.7/1.8 per matrix |
| Database | Oracle Database 11.2.0.3+ / 12.1 (Oracle XE is **not** supported by the matrix); JDBC thin 12.1.0.2 |
| IDE project format | JDeveloper `.jws` / `.jpr` (hand-written, unverified) |
| UI | ADF Faces rich client (`af:` tags) in JSFF page fragments, bounded task flows, ADF Model bindings |

## 2. Workspace layout

```
PinsApp.jws                       JDeveloper workspace (hand-written)
Model/                            ADF "Model" project
  src/com/example/pins/rules      pure business rules - no datastore, no ADF (Money, RatingEngine, PolicyStatus, ClaimStatus, LedgerRules, FinanceRules, Validators, PasswordHasher, exceptions)
  src/com/example/pins/svc        transactional JDBC services (Db, Auth, Customer, Policy, Claim, Billing, Finance, Ledger, Admin, Document, Report, Job, Audit)
  src/com/example/pins/am         PinsFacade - wires the services (singleton for the web tier, plain constructor for tools/tests)
  src/com/example/pins/tools      ProvisionUsers, JobRunner (command-line, refuse non-demo databases)
  src/com/example/pins/model      ADF Business Components: PinsAppModule (+ client interface, impl), 26 view objects, bc4j.xcfg, Model.jpx
  adfmsrc/META-INF/adfm.xml       ADF Model registry (syntax unverified)
  test/                           JUnit 4 tests
ViewController/                   ADF "ViewController" web project
  src/.../view                    SessionBean, ShellBean, FormBean, ExportServlet, SessionGuardFilter, JobSchedulerListener, DataBindings.cpx, pageDefs/*.xml
  public_html                     main.jspx, login.jspx, fragments/*.jsff, WEB-INF (web.xml, weblogic.xml, adfc-config.xml, flows/*-flow.xml, faces-config.xml, trinidad-config.xml)
db/                               01_schema.sql, 02_seed.sql, 03_reset.sql, count-seed.sql
config/                           pins.properties.template, weblogic-datasource.md
tools/qa, scripts                 generators, static checks, LOC, build helpers
```

## 3. Layers and call path

```
Browser
  -> Faces Servlet / ADF Faces (main.jspx hosts one af:region; ShellBean.getDynamicTaskFlowId picks the flow)
  -> bounded task flow  (WEB-INF/flows/<flow>-flow.xml, page fragment fragments/<flow>.jsff)
  -> ADF Model binding  (DataBindings.cpx -> pageDefs/<flow>PageDef.xml: methodAction / iterator / tree)
  -> ADF BC data control PinsAppModuleDataControl -> PinsAppModuleImpl  (client interface PinsAppModule, 57 methods)
       write method : converts strings to typed values, calls a service, refreshes open view objects, wraps rule errors in JboException
       loader method: AuthService.check(token, permission), sets bind variable Authorized='Y', executes a custom-SQL view object
  -> PinsFacade -> svc.*Service -> Db.inTx -> JDBC (Oracle)
  -> rules.* (pure functions, called by the services)
```

Design decisions that a modernization team must know:

* **Business rules, authorization, transactions and audit live in the `svc` and `rules` packages, not in ADF entity objects.** The view objects are *read-only custom-SQL* (no entity objects, no ADF BC validation or transaction handling). Writes never go through ADF BC entity caching or `commit` of the ADF transaction.
* **One DB transaction per service operation** (`Db.inTx`): commit on success; rollback on any exception; for `ValidationException` / `AccessDeniedException` an extra separate-connection audit row (`entity=REQUEST`, outcome `REJECTED`/`DENIED`) is written after the rollback.
* **Authorization at the trusted boundary:** every service call starts with `AuthService.require(c, token, permission)` (session lookup, idle-timeout check, role-permission lookup). The UI only hides controls (`sessionBean.canQuote`, ...); hiding is not the control.
* **Read protection:** each view object has `WHERE NVL(:Authorized,'N') = 'Y'`; only loader methods that passed `auth.check` set it, so an iterator that is never loaded, or loaded by an unauthorised user, returns no rows.
* **Session:** the opaque session token is held in the JSF session scope bean `SessionBean`; `SessionGuardFilter` protects `/faces/*`, `/download`, `/report`. The token is also persisted in `pins_session` (idle timeout `session.timeout.minutes`).
* **Money:** integer minor units (`NUMBER(15)`); `Money` parses/formats; basis-point arithmetic is integer.
* **Passwords:** PBKDF2WithHmacSHA1, 10,000 iterations, 256-bit, per-user salt stored beside the hash; lockout after `lockout.max.failures` for `lockout.minutes`. No passwords in seed data; `tools.ProvisionUsers` sets them from `PINS_DEMO_PASSWORD`.

## 4. Runtime wiring

| Concern | Mechanism | Where |
|---|---|---|
| Web tier DB access | JNDI DataSource `java:comp/env/jdbc/pinsDS` (resource-ref `jdbc/pinsDS`) | `Db.fromJndi`, `web.xml`, `config/weblogic-datasource.md` |
| ADF BC data source | `bc4j.xcfg` custom property `ns0:JDBCDataSource="java:comp/env/jdbc/pinsDS"` | `Model/src/.../services/common/bc4j.xcfg` |
| Standalone / tests / tools | `-Dpins.config=<file>` or env `PINS_CONFIG`; `PINS_DB_URL/USER/PASSWORD` override the file; non-loopback URL refused | `Db`, `PinsFacade.shared()` |
| Scheduler | `JobSchedulerListener` (ServletContextListener) runs all jobs every `-Dpins.jobs.intervalMinutes` as `PINS_BATCH_USER`; disabled if unset. Command-line alternative: `tools.JobRunner` | `ViewController/.../JobSchedulerListener.java` |
| Documents / reports | `ExportServlet`: `/download?doc=<id>`, `/report?name=POLICIES|CLAIMS|BILLING|JOBS` | `ExportServlet.java`, `DocumentService.download`, `ReportService.csv` |
| Task flows | 8 bounded flows: dashboard, customers, policies, claims, billing, reinsurance, ledger, admin; each a single-view flow with a pageFlow-scoped `FormBean` (`form`) | `WEB-INF/flows`, `FormBean` |

## 5. Module dependencies (summary; full list in DEPENDENCY_INVENTORY.md)

```
rules  <-  svc  <-  am(PinsFacade)  <-  model(ADF BC AM impl)  <-  ViewController (beans, servlet, listener, bindings)
```
`rules` imports nothing but the JDK. `svc` imports `rules` and `java.sql`. Only `model` and `ViewController` import Oracle ADF / JSF / servlet APIs. `tools/qa/static-check.py` enforces that the core packages do not import ADF, JSF or servlet classes.

## 6. Cross-module data flow (who calls whom, at business level)

| Event | Modules touched in the **same transaction** |
|---|---|
| Bind a policy | Policy -> Billing (invoice row) -> Ledger (PREMIUM_RECEIVABLE / PREMIUM_REVENUE) -> Audit |
| Refer a quote (quote above threshold or old building in flood zone) | Policy -> Task (referral task) -> Notification (underwriters) -> Audit |
| Pay an invoice / installment | Billing -> Ledger (CASH / PREMIUM_RECEIVABLE) -> Audit |
| Pay a claim | Claim -> Ledger (CLAIMS_PAID / CASH) -> Audit |
| Approve a refund | Finance(refund) -> Billing (invoice paid amount, status) -> Ledger (PREMIUM_REVENUE / CASH) -> Audit |
| Cede a policy | Finance -> Ledger (CEDED_PREMIUM_EXPENSE / REINSURANCE_PAYABLE) -> Audit |
| Accrue / pay commission | Finance -> Ledger (COMMISSION_EXPENSE / COMMISSION_PAYABLE, then COMMISSION_PAYABLE / CASH) -> Audit |
| Receive recovery | Finance -> Ledger (CASH / RECOVERIES) -> Audit |
| Batch jobs | Job -> Policy/Billing/Claim/Task tables directly (SQL) ; LEDGER_CHECK reads the ledger |

## 7. What is *not* implemented (honest list; see KNOWN_LIMITATIONS.md)

No ADF entity objects / updatable view objects, no ADF security (JAAS/OPSS) - authentication is application-level; no real payment, e-mail, reinsurer or fraud-vendor integration; no printing; no multi-currency; no UI in languages other than English; ledger has no period close or reversal entries.
