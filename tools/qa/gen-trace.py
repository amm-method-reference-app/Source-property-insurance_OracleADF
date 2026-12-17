"""Generates docs/modernization/WORKFLOW_TRACEABILITY.md (the table part) by scanning the source:
fragment button -> binding id -> AM method -> service method -> permission, tables, ledger, audit.
Text scan only: it reads source, it does not run anything. Usage: python -I tools/qa/gen-trace.py"""
import os, re

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
def rd(p):
    with open(os.path.join(ROOT, p), encoding='utf-8') as f: return f.read()

SVC = 'Model/src/com/example/pins/svc/'
svc_src = {n: rd(SVC + n + 'Service.java') for n in ('Auth', 'Customer', 'Policy', 'Claim', 'Billing', 'Finance', 'Admin', 'Document', 'Job', 'Ledger', 'Report', 'Audit')}
field = {'auth': 'Auth', 'customers': 'Customer', 'policies': 'Policy', 'claims': 'Claim', 'billing': 'Billing', 'finance': 'Finance', 'admin': 'Admin',
         'documents': 'Document', 'jobs': 'Job', 'ledger': 'Ledger', 'reports': 'Report', 'audit': 'Audit'}

def method_chunk(src, name):
    m = re.search(r'\n    (?:public|private|static|protected)[^\n;{]*\b%s\(' % re.escape(name), src)
    if not m: return ''
    start = m.start(); nxt = re.search(r'\n    (?:public|private|protected|static)\s', src[m.end():])
    return src[start: m.end() + (nxt.start() if nxt else len(src))]

def analyse(cls, meth):
    src = svc_src[cls]; body = method_chunk(src, meth)
    seen = set(); extra = ''
    pending = [body]
    while pending:
      cur = pending.pop()
      for helper in set(re.findall(r'\b(\w+)\(', cur)):
        if helper not in seen and helper != meth and re.search(r'\n    (?:public\s+)?(?:private\s+)?static[^\n;{]*\b%s\(|\n    private[^\n;{]*\b%s\(' % (helper, helper), src):
            seen.add(helper); ch = method_chunk(src, helper); extra += ch; pending.append(ch)
    text = body + extra
    perms = sorted(set(re.findall(r'(?:require|check)\([^"\n]*"([A-Z_]+)"', text)) | set(re.findall(r'rows\(token, "([A-Z_]+)"', text)))
    perms = sorted(set(perms) | (set(re.findall(r'"([A-Z][A-Z_]{3,})"', text)) & SEEDED))
    if meth == 'changePassword': perms = ['(own session only)']
    tables = sorted(set(t.lower() for t in re.findall(r'\b(pins_[a-z_]+)\b', text, re.I)) - {'pins_seq'})
    led = sorted(set(re.findall(r'LedgerService\.post\(c, "(\w+)"', text)))
    aud = 'yes' if 'AuditService.record' in text else ('read' if 'search' in meth.lower() else 'via Db.inTx failure audit')
    return perms, tables, led, aud

SEEDED = set(re.findall(r"'([A-Z_]+)' FROM dual", rd('db/02_seed.sql'))) | set(re.findall(r"SELECT '([A-Z_]+)' p FROM dual", rd('db/02_seed.sql')))
impl = rd('Model/src/com/example/pins/model/services/PinsAppModuleImpl.java')
am_to_svc = {}
for m in re.finditer(r'public\s+[\w.<>\[\]]+\s+(\w+)\(([^)]*)\)\s*\{(.*?)\n    \}', impl, re.S):
    calls = re.findall(r'f\(\)\.(\w+)\.(\w+)\(', m.group(3))
    am_to_svc[m.group(1)] = calls

pagedefs = {}
for fn in os.listdir(os.path.join(ROOT, 'ViewController/src/com/example/pins/view/pageDefs')):
    t = rd('ViewController/src/com/example/pins/view/pageDefs/' + fn)
    for bid, mname in re.findall(r'<methodAction id="(\w+)"[^>]*MethodName="(\w+)"', t): pagedefs[(fn.replace('PageDef.xml', ''), bid)] = mname

rows = []
for fn in sorted(os.listdir(os.path.join(ROOT, 'ViewController/public_html/fragments'))):
    flow = fn.replace('.jsff', ''); t = rd('ViewController/public_html/fragments/' + fn)
    for text, bid in re.findall(r'<af:button text="([^"]+)" actionListener="#\{bindings\.(\w+)\.execute\}"', t):
        am = pagedefs.get((flow, bid))
        rows.append((flow, text, bid, am))
    for rep in re.findall(r'destination="/report\?name=(\w+)"', t): rows.append((flow, 'Download %s (CSV)' % rep, '(servlet)', 'ExportServlet /report'))
    if 'download?doc=' in t: rows.append((flow, 'Download (per document row)', '(servlet)', 'ExportServlet /download'))

out = ['| Flow | UI action | Binding | AM method | Service call | Permission | Tables touched | Ledger journal | Audit |', '|---|---|---|---|---|---|---|---|---|']
unresolved = 0
for flow, text, bid, am in rows:
    if am in ('ExportServlet /report', 'ExportServlet /download'):
        if 'report' in am: out.append('| %s | %s | %s | %s | `ReportService.csv` | REPORT | per report (pins_policy / pins_claim / pins_invoice / pins_job_run) | - | yes (REPORT EXPORT) |' % (flow, text, bid, am))
        else: out.append('| %s | %s | %s | %s | `DocumentService.download` | CUSTOMER_READ | pins_document, pins_audit | - | yes (DOCUMENT VIEW) |' % (flow, text, bid, am))
        continue
    calls = am_to_svc.get(am, [])
    if not calls:
        # loader method: authorizes and runs a view object query
        m = re.search(r'public\s+void\s+%s\(([^)]*)\)\s*\{(.*?)\n    \}' % am, impl, re.S)
        vo = re.findall(r'open\("(\w+)",\s*token,\s*"([A-Z_]+)"', m.group(2)) if m else []
        out.append('| %s | %s | %s | `%s` | view-object query %s | %s | read-only SQL in the view object | - | no |' % (
            flow, text, bid, am, ', '.join(sorted(set(v[0] for v in vo))) or '(none)', ', '.join(sorted(set(v[1] for v in vo))) or '?'))
        if not vo: unresolved += 1
        continue
    svc_cell, perms, tables, led, aud = [], set(), set(), set(), set()
    for fld, sm in calls:
        cls = field[fld]; svc_cell.append('`%sService.%s`' % (cls, sm))
        p, t, l, a = analyse(cls, sm); perms |= set(p); tables |= set(t); led |= set(l); aud.add(a)
    out.append('| %s | %s | %s | `%s` | %s | %s | %s | %s | %s |' % (flow, text, bid, am, ', '.join(svc_cell), ', '.join(sorted(perms)) or '?', ', '.join(sorted(tables)) or '?', ', '.join(sorted(led)) or '-', '/'.join(sorted(aud))))

head = open(os.path.join(ROOT, 'tools/qa/trace-header.md'), encoding='utf-8').read()
with open(os.path.join(ROOT, 'docs/modernization/WORKFLOW_TRACEABILITY.md'), 'w', encoding='utf-8', newline='\n') as f:
    f.write(head.rstrip('\n') + '\n\n' + '\n'.join(out) + '\n')
print('trace rows: %d, loaders without a view-object open(): %d' % (len(rows), unresolved))
