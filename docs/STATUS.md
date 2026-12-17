# Status: Verified by execution / Statically checked / Not run

## Verified by execution
Only helper scripts ran, on a Windows host with PowerShell and Python 3.14: `scripts/count-loc.ps1`, `tools/qa/static-check.py`, `java-xref.py`, `role-matrix.py`, `gen-ui.ps1`, `gen-trace.py`. Tooling probe: no `java`, `javac`, `ant`, `mvn`, `docker` or working WSL on this host, so **no compilation or build was possible**. **No application code, SQL or test has been executed.**

## Statically checked (`python -I tools/qa/static-check.py`, last run: no problems)
* 68 XML-family files (`.xml .xcfg .cpx .jpx .jpr .jws .jspx .jsff`) are well-formed. This does not prove they are valid ADF metadata.
* 41 Java files (34 application, 7 test): brace/paren/bracket balance and package-equals-directory.
* The core packages (`rules`, `svc`, `am`, `tools`) import no ADF, JSF or servlet classes.
* All 30 schema tables are referenced consistently; every `pins_*` name used in Java, view-object SQL, seed and reset exists in the schema; the reset script clears every table.
* 16 permission names required by services are all seeded.
* Application module: every method in `PinsAppModule.xml` is in the client interface and in the implementation (57); 26 view usages point to existing view-object files, each with the `Authorized` guard.
* 9 page definitions: every `methodAction` names an application-module method, every iterator binds a view usage; `DataBindings.cpx` page paths exist; every `#{bindings.x}` in a fragment is defined; every `#{sessionBean.x}`/`#{shellBean.x}` has a getter and every listener method exists; 8 task flows exist and their views exist; classes named in `web.xml` exist.
* `af:` tags and attributes in the generated pages were compared with the Oracle 12.1.3 tag reference (panelFormLayout has no `label`; `af:button` replaces the deprecated commandToolbarButton; table, inputText, inputFile, inputDate, selectOneChoice, region attributes) when the generator was written. That is a reading, not a validation.
* Added in the review pass: AM method signatures agree between `PinsAppModule.xml`, the client interface and the implementation (types, names, order); EL roots are registered managed beans (`form`, `sessionBean`, `shell`) whose classes exist and are `Serializable`; `web.xml` mappings name declared filters/servlets, the welcome file exists, `CpxFileName` points to an existing `.cpx`; each task flow's id equals its file name and its default activity is a declared view; `java-xref.py` resolved 202 facade call sites (method exists, argument count) and flags unimported class names and Java 8+ syntax (mutation-tested: it catches a planted wrong call); `role-matrix.py --strict` finds 0 buttons shown to a role whose seeded permissions cannot perform them. The new web.xml checks were mutation-tested too.
* Limits: text matching, not a parser or compiler. A passing run does not prove that the code compiles, that EL resolves at runtime, or that a SQL statement is valid on Oracle.

## Not run
Java compile of anything; all 84 JUnit tests (43 need no database); `01_schema.sql`, `02_seed.sql`, `03_reset.sql`, `count-seed.sql` on Oracle (seed row counts are what the script is written to produce, unknown until run); `ProvisionUsers`, `JobRunner`; opening the workspace in JDeveloper; WebLogic deployment, JNDI data source, any page, task flow, scheduler, download or report; backup and restore.

## Written from memory or reconstructed (unverified against Oracle documentation)
View-object custom-SQL XML and ADF BC `ViewUsage`/`ClientInterface` shape; `adfm.xml`; `Model.jpx`; `.jws` and `.jpr` files; ADF filters and `weblogic.xml` `library-ref` in `web.xml`/`weblogic.xml`; `DataControls.dcx` (absent). Details in `docs/modernization/KNOWN_LIMITATIONS.md`.

## Review pass 2 (technical review and remediation)
See `docs/ADF_METADATA_VALIDATION.md` for item-by-item results. Fixed: missing Trinidad `ResourceServlet` (/afr/*, /adf/*) in `web.xml`; welcome file pointing at a non-existent resource (now `index.html`); `CpxFileName` added (name unverified); buttons offered to roles that could never use them (`SessionBean` flags + `gen-ui.ps1`); the generator wrote BOMs.

## Changes made in the earlier final pass
* Added the **financial ledger** (`pins_ledger`, `LedgerRules`, `LedgerService`, ledger flow, `LEDGER_CHECK` job) and **document retrieval** (`ExportServlet`, `DocumentService.list/describe/download`).
* Restructured to the JDeveloper layout `Model/` + `ViewController/`; replaced the plain-JSF page layer with ADF Business Components, ADF Model bindings and 8 bounded task flows.
* Closed audit gaps: rejected and denied operations are audited; `AuditService.search` and `CustomerService.search` now check permissions.
* Replaced `ServiceIntegrationTest` (fixed seeded ids, order dependent) with `SecurityIntegrationTest`, `WorkflowIntegrationTest`, `TestSupport`, `StatusRulesTest`, `LedgerRulesTest`: tests build their own uniquely named data and skip without a database.
* Static checking found and I fixed: UTF-8 byte-order marks written by PowerShell into 58 Java/XML files (javac would reject a BOM in Java source), a mis-substituted EL expression (earlier pass), and a leftover debug expression in `SessionBean`.
* Fixed during the final pass after reading service code: two documentation claims in the generated trace (report permission, download audit action), the `renew` permission in BUSINESS_RULES.

## Known defects and gaps
See `docs/modernization/KNOWN_LIMITATIONS.md`. Highlights: no entity objects (writes are JDBC services), application-level (not ADF/OPSS) security, no ledger reversals or period close, cancellation does not refund or reverse, constants-only rating, SHA-1 PBKDF2 at 10,000 iterations.
