# PINS - legacy property-insurance application (Oracle ADF 12.1.3)

A **synthetic, non-production legacy source repository** written in the style of an Oracle ADF 12.1.3 / WebLogic 12.1.3 application (Java 7 source level, ADF Business Components, ADF Model bindings, bounded task flows, ADF Faces). It exists as input for **modernization with Method as Code**, not for infrastructure discovery.

> **State: source-complete, NOT compiled, NOT deployed, NOT run.** This machine had no JDK, Ant, JDeveloper, WebLogic or Oracle Database. What was run: XML/brace/cross-reference static checks, generators and the line-count script. Every JUnit test is unexecuted. See `docs/STATUS.md` and `docs/modernization/KNOWN_LIMITATIONS.md`.

Synthetic data only. No credentials, binaries or Oracle libraries are in the repository.

## Business scope (all implemented in source)
Customers and properties; policies (quote, referral, bind, activate, endorse, renew, cancel, reinstate); rating; underwriting and moratoria; claims (FNOL, reserve, pay with approval limit, settle/deny/close, fraud flag, recoveries); billing (invoices, payments, payment plans, four-eyes refunds, commissions); reinsurance (treaties, cessions); **double-entry financial ledger** with trial balance and a balance-check job; **document upload and retrieval**, letters, tasks, notifications; CSV reports; administration; audit; six batch jobs.

## Modernization documents - `docs/modernization/`
| File | Content |
|---|---|
| `CURRENT_STATE_ARCHITECTURE.md` | layers, call path, runtime wiring, cross-module flows |
| `FUNCTIONAL_INVENTORY.md` | capabilities by area, counts, role visibility |
| `BUSINESS_RULES.md` | rules, state machines, rating factors, ledger postings, jobs, with source and test per rule |
| `DATA_MODEL.md` | 30 tables, constraints, relationships, design observations |
| `WORKFLOW_TRACEABILITY.md` | **generated**: every UI action -> binding -> AM method -> service -> permission, tables, ledger, audit |
| `DEPENDENCY_INVENTORY.md` | libraries, package rules, module dependencies, configuration inputs |
| `TEST_COVERAGE.md` | test classes, properties, gaps, how to run |
| `KNOWN_LIMITATIONS.md` | unverified ADF artefacts, deviations, functional and security gaps |

Other: `docs/ADF_METADATA_VALIDATION.md` (what Oracle documentation confirmed and what it did not), `docs/STATUS.md` (what was and was not verified), `docs/BRING-UP.md` (ordered setup), `docs/SOURCE_INVENTORY.md` (every file), `docs/project-summary.html`, `docs/token-usage-and-time.html`.

## Layout
```
PinsApp.jws  build.xml  .gitignore
Model/        rules / svc / am / tools / model (ADF BC) , test/ , adfmsrc/
ViewController/  src (beans, servlet, filter, listener, DataBindings.cpx, pageDefs)  public_html (jspx, jsff, WEB-INF, task flows)
db/           01_schema.sql  02_seed.sql  03_reset.sql  count-seed.sql
config/       pins.properties.template  weblogic-datasource.md
scripts/      check-env.ps1  build-and-test.ps1  count-loc.ps1
tools/qa/     static-check.py  java-xref.py  role-matrix.py  gen-ui.ps1  gen-trace.py  trace-header.md
docs/
```

## Size (measured by `scripts/count-loc.ps1` on 2026-12-17; code = nonblank, non-comment-only lines)
| Category | Files | Code lines |
|---|---|---|
| Java: rules + svc + am + tools | 26 | 2,007 |
| Java: ADF BC implementation classes | 2 | 317 |
| Java: ViewController beans, servlet, filter, listener | 6 | 236 |
| **Application Java total** | **34** | **2,560** |
| Java: JUnit tests | 7 | 635 |
| SQL | 4 | 238 |
| XML: Model (26 view objects, AM, config) | 31 | 854 |
| XML: ViewController (bindings, page defs, task flows, config) | 24 | 957 |
| JSPX / JSFF pages | 10 | 750 |
| Scripts and QA tools | 8 | 764 |

The skill default of ~10,000 lines was **not** pursued: correctness and consistency were prioritised, as requested. Categories are never summed across kinds of file.

## Quick start (nothing below has been run here)
1. `scripts\check-env.ps1`, then follow `docs/BRING-UP.md`.
2. Set `PINS_DB_URL` (loopback only), `PINS_DB_USER`, `PINS_DB_PASSWORD`, `PINS_DEMO_PASSWORD` in your shell. Never commit them.
3. `db/01_schema.sql` then `db/02_seed.sql` (refuses a non-demo or non-empty database), then `tools.ProvisionUsers`.
4. `python -I tools/qa/static-check.py`, `java-xref.py`, `role-matrix.py --strict` (run anywhere), `scripts\build-and-test.ps1` (needs JDK 7/8, Ant and jars in `lib/`).
5. Open `PinsApp.jws` in JDeveloper 12.1.3 (expect to correct hand-written project and ADF metadata first).

## Regenerating generated files
`tools/qa/gen-ui.ps1 -Root <repo>` regenerates fragments, page definitions, task flows, `main.jspx`, `login.jspx`, `DataBindings.cpx`, `adfc-config.xml` from `PinsAppModule.xml` and the view objects (fails if a button references a missing method or view object). `tools/qa/gen-trace.py` regenerates `WORKFLOW_TRACEABILITY.md`.
