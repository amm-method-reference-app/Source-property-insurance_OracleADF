# Test Coverage

## Status

| Label | Meaning here |
|---|---|
| **Not run** | Every JUnit test in this repository. No JDK, Ant, Oracle Database or ADF libraries were available, so nothing has been compiled or executed. Treat the tests as a *specification of intended behaviour* until they are run. |
| **Statically checked** | `tools/qa/static-check.py`: XML well-formedness, brace/paren balance, package/directory match, table names vs schema, permission names vs seed, AM interface vs implementation vs XML, page-definition bindings vs AM/view objects, EL bean properties, no ADF imports in core packages. It is **not** a compiler. |

## Test classes (counts are `@Test` methods, counted by script)

| Class | Tests | Needs database | Subject |
|---|---|---|---|
| `RulesTest` | 21 | no | money parsing/formatting, rating factors and referral, validators, CSV escaping, password hashing |
| `FinanceRulesTest` | 10 | no | cession, installment split, commission, refund check, recovery receipt, template rendering, moratorium |
| `LedgerRulesTest` | 7 | no | balanced pairs, rejection of unbalanced/one-sided journals, natural balance |
| `StatusRulesTest` | 5 | no | exhaustive policy and claim transition matrices, terminal states, payable/workable flags |
| `SecurityIntegrationTest` | 14 | yes | wrong/unknown login, lockout, admin reset, logout, missing token, role denial (agent/billing), denial audited, password rules, self-deactivation, deactivated user, user-name rules |
| `WorkflowIntegrationTest` | 27 | yes | customers, quote-bind-activate with invoice and ledger, illegal transitions, endorsement, 120% cap, referral, moratorium, claim term rules, claim payment and ledger, rollback on over-payment, approval limit, zero/negative amounts, claim lifecycle, assignment, recovery, invoice payment, four-eyes refund, own-refund denial, payment plan and ordered installments, commission idempotence, cession uniqueness, document round trip and safety limits, letters, CSV report, all jobs, audit |
| `TestSupport` | - | yes | shared set-up (not a test) |

Total: 84 test methods (43 pure, 41 integration). Pure tests need only JUnit; integration tests are **skipped** (JUnit `Assume`) unless `-Dpins.config=...` and `PINS_DEMO_PASSWORD` are set.

## Properties the baseline is designed to have

* **No fixed generated ids.** Integration tests create their own users (`TestSupport.user(role)`), customers, properties and policies with random-suffixed names, and use ids returned by the services. The only environment assumption is one seeded ADMIN user (`PINS_TEST_ADMIN`, default `demo05`) with a password set by `tools.ProvisionUsers`, and at least one seeded treaty and the `WELCOME` template.
* **Repeatable.** Unique names per run; assertions are relative (before/after, per-record), never on global counts, except `countUnbalancedJournals() == 0`, which holds only if the whole ledger is balanced.
* **Transaction cases.** Over-payment rolls back claim, payment and ledger rows (`paymentAboveReserveRollsBack...`); ledger balance is asserted after money workflows.
* **Authorization cases** call services directly with a token of the wrong role; UI gating is not relied upon.

## Rule-to-test traceability

BUSINESS_RULES.md names, for every rule, the test class that covers it. Rules marked "- (Not run)" have **no** dedicated test: C4 (search bound), P8 (row locking and events), and concurrency in general.

## Known gaps in the baseline

1. No test for concurrent updates (two sessions on one policy/claim/invoice); locking is by `SELECT ... FOR UPDATE` and is untested.
2. No tests for `ExportServlet`, `SessionGuardFilter`, `JobSchedulerListener`, beans, task flows or page definitions; they need a servlet/ADF container.
3. No test of the ADF BC layer (`PinsAppModuleImpl`, view objects); needs the ADF runtime.
4. Seed and reset scripts and `ProvisionUsers` are untested.
5. Integration tests share one database; running them in parallel is untested.
6. `StatusRulesTest` mirrors the transition tables, so a change to both the code and the test passes silently; the tables are the specification in BUSINESS_RULES.md.

## How to run (once a JDK 7/8, Ant, `lib/ojdbc7.jar`, `lib/junit-4.x.jar`, `lib/hamcrest-core-1.3.jar` exist)

```powershell
powershell -File scripts\build-and-test.ps1                                   # pure tests only; integration tests skip
$env:PINS_DEMO_PASSWORD = '<demo password you choose>'                         # never commit it
powershell -File scripts\build-and-test.ps1 -Config config\pins.properties     # all tests, needs the demo database
```
