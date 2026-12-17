# Workflow Traceability

Status: **statically derived from source, not executed.** Re-generate with `python -I tools/qa/gen-trace.py` after any change.

Every UI action in the eight bounded task flows is listed with the path it takes:

```
JSFF button  ->  page-definition methodAction (ADF Model)  ->  PinsAppModule client method (ADF BC)
             ->  service method (com.example.pins.svc)     ->  permission check + SQL tables + ledger journal + audit row
```

How to read the columns

* **Binding** – the `methodAction` id in `ViewController/src/com/example/pins/view/pageDefs/<flow>PageDef.xml`.
* **AM method** – method in `Model/src/com/example/pins/model/services/PinsAppModuleImpl.java`. Write methods delegate to a service; *loader* methods authorize the session and execute view objects (read-only SQL in `Model/src/com/example/pins/model/views/*.xml`).
* **Permission / tables / ledger / audit** – found by scanning the service method and the private helpers it calls. The scan is a text match, so a permission or table reached only through a helper in another class is not shown; treat it as a pointer into the source, not as proof.
* Every service call runs in one transaction (`Db.inTx`). A `ValidationException` or `AccessDeniedException` rolls back and writes a separate `REQUEST` / `REJECTED|DENIED` audit row.

## Actions

