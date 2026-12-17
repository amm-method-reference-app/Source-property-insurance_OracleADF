# ADF metadata validation record

Method: each item was compared with the Oracle Fusion Middleware 12.1.3 documentation pages named below (fetched 2026-12-17). "Confirmed" means the page shows the same element, attribute, class or location. "Not documented" means the page has no sample, so the item stays **unverified**; nothing here was validated by JDeveloper, a schema, or a running server. Web search was unavailable, and the API reference pages for `ADFBindingFilter` and `TrinidadFilter` returned 404.

Sources: `develop/appx-adf-xml-files.htm` (appendix: ADF XML files), `develop-faces/adf-faces-configuration.htm` (appendix A, ADF Faces configuration), `develop/task-flow-regions.htm`, `develop/adf-bc-application-modules.htm`.

| Artefact | What was compared | Result | Action taken |
|---|---|---|---|
| `Model.jpx` | Example A-1 in the XML appendix | **Confirmed shape**: `JboProject`, `DesignTime/Attr` (`_appModuleNames0`, `_jprName`, `_jbo.TypeMapEntries`, `_NamedConnection`), `Containee ... ObjectType="JboPackage"`. Ours uses `Version="12.1.3.0.0"` where the sample shows a build number; our `_NamedConnection` value `pinsDS` and `_jprName` relative path are our own and unchecked. | none |
| `adfm.xml` | A.4 "Registry of Registries" | **Partly confirmed**: file name, location `adfmsrc/META-INF/adfm.xml`, four registry kinds (`DataBindingRegistry`, `DataControlRegistry`, `BusinessComponentServiceRegistry`, `BusinessComponentProjectRegistry`). **Element syntax inside is not documented**. The doc also says the *user-interface* project's `adfm.xml` lists `DataBindings.cpx`; ours has no `ViewController/adfmsrc/META-INF/adfm.xml`. | Left as is; flagged. Not invented, because the syntax is not documented. JDeveloper regenerates this file. |
| `DataBindings.cpx` | A.4 sample (pageMap, pageDefinitionUsages, `BC4JDataControl` with `Package`/`Configuration`) | **Confirmed shape**; location `src` of the UI project matches. | none |
| Page definitions | A.4 / task-flow-regions samples | `taskFlow` binding for a dynamic region **confirmed** (`taskFlowId="${bean.dynamicTaskFlowId}" activation="deferred"`). The doc's bean returns `TaskFlowId`; ours returns a `String`, which the page says is also allowed ("EL expression that evaluates to String or TaskFlowId"). Region refreshes when the `taskFlowId` value changes (23.5.2). | none |
| `bc4j.xcfg` | 13.x sample and A.4 | **Confirmed**: location `./common` under the application module's package, `Package`+`Configuration` lookup. | none |
| View-object XML (`<SQLQuery>`, `<Variable>`, `<ViewAttribute>`) | Application-module chapter | **Not documented** on the pages reachable. Only the `ViewUsage` element (Example 13-1) was shown, and ours matches it. | Left as is; flagged unverified. |
| `ClientInterface` XML | Application-module chapter | **Not documented** as XML (the guide shows only the generated Java interface, which ours mirrors). | Static check now compares XML, interface and implementation signatures (types and names, in order). |
| `web.xml` FacesServlet and `/faces/*` mapping | Appendix A, Example A-1 | **Confirmed**. | none |
| `web.xml` Trinidad filter | A.2.2 prose | **Class `org.apache.myfaces.trinidad.webapp.TrinidadFilter` confirmed**; mapping to the Faces servlet with `FORWARD` and `REQUEST` dispatchers confirmed. | none |
| `web.xml` resource servlet | A.2.2 prose | **Class `org.apache.myfaces.trinidad.webapp.ResourceServlet` and mappings `/afr/*`, `/adf/*` confirmed. Ours was missing this entirely.** | **Added** the servlet and both mappings. |
| `web.xml` `javax.faces.STATE_SAVING_METHOD=client` | A.2.2 | **Confirmed**. | none |
| `web.xml` `CHECK_FILE_MODIFICATION` | A.2.3 | **Confirmed** (default false; keep false for deployment). | **Added** explicit `false`. |
| `web.xml` `ADFBindingFilter` | A.2.3 note | The guide only says an "ADF binding filter" and an application-binding-container context parameter are added. **Class name and parameter name are not shown.** `oracle.adf.model.servlet.ADFBindingFilter` and `CpxFileName` are from memory. | **Added** `CpxFileName` (marked unverified in the file); filter name left as is. |
| `web.xml` filter order | A.2.2 tip | Filters run in the listed order. Ours: Trinidad (mapped to the servlet), ADF binding, SessionGuard. Order not otherwise specified by the doc. | none |
| `web.xml` welcome file | n/a | `faces/login.jspx` is not a real resource, and a welcome file must be one. | **Fixed**: `index.html` (new, redirects to `faces/login.jspx`). |
| `weblogic.xml` `library-ref adf.oracle.domain` | not in the pages reachable | **Not documented.** | Left as is; flagged unverified. |
| `.jws`, `.jpr` | A.4 mentions `.jpr` only as the `_jprName` target | **Not documented.** | Flagged; documented JDeveloper-regenerates fallback in BRING-UP. |
| `adf-config.xml` | A.4: `application_root\.adf\META-INF` | **Location confirmed**; our contents are minimal. | none |
| `DataControls.dcx` | A.4 | Needed only for non-BC data controls; absent is consistent. | none |
| ADF Faces tags | 12.1.3 tag reference (earlier pass) | Compared in the earlier pass only. | none |

## Defects the review found in our own repository (fixed)

1. Resource servlet missing, so ADF Faces could not serve styles, images or scripts (above).
2. Welcome file pointed at a non-existent resource (above).
3. The UI offered buttons the role could never use: Bind/Activate to AGENT, Endorse/Cancel/Reinstate to UNDERWRITER and AGENT, Approve/Reject refund to BILLING, and Create customer / Add property / Update customer to UNDERWRITER. They were denied by the service with an error message, so no security issue, but the UI contradicted `docs/modernization/FUNCTIONAL_INVENTORY.md`. `SessionBean` gained `canCustomerWrite`, `canBind`, `canPolicyAdmin`, `canRefundApprove`; `gen-ui.ps1` renders each button with the matching flag; `tools/qa/role-matrix.py` proves 0 combinations are offered but denied.
3. `gen-ui.ps1` wrote UTF-8 with a byte-order mark; it now writes without one.

## Compilation risks that no static check here can detect

* Whether the ADF libraries expose the methods used in `PinsAppModuleImpl` (`findViewObject`, `setNamedWhereClauseParam`, `setMaxFetchSize`, `isExecuted`, `executeQuery`) with the used signatures. They are standard `oracle.jbo.ViewObject` methods from memory of the 11g/12c API.
* `org.apache.myfaces.trinidad.model.UploadedFile` methods (`getInputStream`, `getFilename`, `getContentType`).
* Generic type inference, unchecked conversions, missing `throws` clauses and checked-exception handling in anonymous `Db.Work` classes (`java-xref.py` only flags a few patterns).
* Oracle SQL syntax of every statement in Java, in view-object XML and in the seed/reset PL/SQL.
* ADF runtime failures: bind-variable binding of `:Authorized` and friends by name, `setNamedWhereClauseParam` on variables declared `Kind="where"`, JNDI data source lookups from `PinsFacade.shared()`, and EL resolution of `#{pageFlowScope.form.values[...]}` into `Date` and `Boolean` parameters.
