# Dependency Inventory

## 1. Third-party and platform libraries (none are bundled in this repository)

| Dependency | Needed by | Version (from cert matrix / source) | How to obtain | Status |
|---|---|---|---|---|
| Oracle JDK | all | 1.7.0_201+ or 1.8.0_191+ (compile at source/target 1.7) | Oracle download (licence) | not installed here |
| Oracle WebLogic Server | runtime | 12.1.3 | Oracle download | not installed here |
| Oracle ADF runtime + ADF Faces + ADF Model + ADF BC (`oracle.jbo`) | `Model/.../model`, `ViewController`, all `.jspx/.jsff` | 12.1.3 | JDeveloper 12.1.3 / WebLogic ADF install | not installed here |
| Apache MyFaces Trinidad (via ADF) | `trinidad-config.xml`, `FormBean` (`UploadedFile`) | bundled with ADF | with ADF | |
| JSF 2.x, Servlet 3.0 | beans, filter, servlet, listener | provided by WebLogic 12.1.3 | server | |
| Oracle JDBC thin driver | `svc.Db`, tests, tools | ojdbc7 12.1.0.2 | Oracle download | needed in `lib/` for Ant |
| JUnit | tests | 4.x (+ hamcrest-core 1.3) | Maven Central / junit.org | needed in `lib/` for Ant |
| Apache Ant | `build.xml` | 1.8+ | ant.apache.org | optional (JDeveloper can build) |
| Oracle Database | everything | 11.2.0.3+ or 12.1 (XE unsupported per matrix) | Oracle | not installed here |

Only JDK-bundled classes are used by the `rules` and `svc` packages besides JDBC (`javax.crypto` for PBKDF2, `java.sql`, `javax.naming`, `javax.sql`).

## 2. Internal package dependencies

| Package | Depends on | Must not depend on |
|---|---|---|
| `rules` | JDK only | everything else |
| `svc` | `rules`, `java.sql`, `javax.naming/sql` | ADF, JSF, servlet |
| `am` (PinsFacade) | `svc` | ADF, JSF, servlet |
| `tools` | `am`, `svc`, JDBC | ADF, JSF, servlet |
| `model` (ADF BC) | `am`, `rules`, `oracle.jbo.*` | `view` |
| `view` (ViewController) | `am`, `svc` (types), `rules`, JSF, servlet, Trinidad | |
| tests | `rules`, `svc`, `am`, JUnit | ADF, JSF |

Checked by `tools/qa/static-check.py` (core packages import no `oracle.`, `javax.faces`, `javax.servlet`, `org.apache.myfaces` or `com.example.pins.model`).

## 3. Cross-module business dependencies

| Module | Calls into | Mechanism |
|---|---|---|
| Policy | Billing (invoice), Ledger, Task, Notification, Audit | same transaction, direct SQL / `LedgerService.post` |
| Billing | Ledger, Audit | `LedgerService.post` |
| Claims | Ledger, Audit; reads Policy | |
| Finance (refund/plan/commission/cession/recovery) | Billing tables, Ledger, Audit; reads Policy/Claim | |
| Admin | Policy tables (letters), Audit, Notification | |
| Jobs | Policy, Invoice, Claim, Task tables directly; Ledger (read) | bypasses service rules except through SQL conditions (see limitations) |
| Reports/Export | Policy, Claim, Invoice, Job tables; Document table | read-only |
| Every service | `AuthService.require` | session + permission lookup |
| Every operation | `Db.inTx` | transaction + failure audit |

## 4. Configuration inputs

| Name | Kind | Used by |
|---|---|---|
| `PINS_DB_URL`, `PINS_DB_USER`, `PINS_DB_PASSWORD` | env (override file) | `Db` standalone mode |
| `PINS_CONFIG` or `-Dpins.config` | env / system property | `PinsFacade.shared()`, tests, tools |
| `PINS_DEMO_PASSWORD` | env | `tools.ProvisionUsers`, integration tests |
| `PINS_TEST_ADMIN` | env (optional, default `demo05`) | integration tests |
| `PINS_BATCH_USER`, `PINS_BATCH_PASSWORD` | env | `JobRunner`, `JobSchedulerListener` |
| `-Dpins.jobs.intervalMinutes` | system property | `JobSchedulerListener` |
| `jdbc/pinsDS` | WebLogic JNDI data source | `Db.fromJndi`, `bc4j.xcfg` |
| `pins_config` rows | database | limits, thresholds, rates (see DATA_MODEL.md) |
| `config/pins.properties` | git-ignored file, from the `.template` | standalone mode |

## 5. External systems

None. There are no outbound network calls, e-mail, payment, reinsurer, document-management or identity-provider integrations. Anything that looks like one (letters, notifications, cessions, fraud scan) is a local, database-only simulation.
