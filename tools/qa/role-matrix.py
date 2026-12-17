"""UI visibility vs seeded permissions. For every button whose section/flow is rendered for a role (per SessionBean flags),
report the permission the service demands and whether the role holds it. Reports 'offered but denied' combinations.
Usage: python -I tools/qa/role-matrix.py [--strict]   (--strict exits 1 when a role is offered an action it can never perform)
Reads: db/02_seed.sql, ViewController fragments, main.jspx, SessionBean, docs trace generator output (re-derived here)."""
import os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
def rd(p): return open(os.path.join(ROOT, p), encoding='utf-8').read()

seed = rd('db/02_seed.sql')
roles = ['ADMIN', 'UNDERWRITER', 'ADJUSTER', 'BILLING', 'AGENT']
perms = {r: set() for r in roles}
m = re.search(r"FOR r IN \(SELECT 'ADMIN' rc, p FROM \((.*?)\)\) LOOP", seed, re.S)
perms['ADMIN'] = set(re.findall(r"SELECT '([A-Z_]+)'", m.group(1))) | set(re.findall(r"SELECT '([A-Z_]+)' p", m.group(1)))
for r, body in re.findall(r"INSERT INTO pins_permission SELECT '(\w+)', p FROM \((.*?)\);", seed, re.S):
    perms[r] |= set(re.findall(r"SELECT '([A-Z_]+)'", body))
for r in roles: perms[r].add('CUSTOMER_READ')   # INSERT ... SELECT role_code, 'CUSTOMER_READ' FROM pins_role

sb = rd('ViewController/src/com/example/pins/view/SessionBean.java')
flags = {'admin': {'ADMIN'}, 'canQuote': {'ADMIN', 'UNDERWRITER', 'AGENT'}, 'canUnderwrite': {'ADMIN', 'UNDERWRITER'},
         'canClaims': {'ADMIN', 'ADJUSTER'}, 'canCustomerWrite': {'ADMIN', 'AGENT'}, 'canBind': {'ADMIN', 'UNDERWRITER'}, 'canPolicyAdmin': {'ADMIN'}, 'canRefundApprove': {'ADMIN'}, 'canBilling': {'ADMIN', 'BILLING'}}
for name, expect in flags.items():   # verify the table above still matches SessionBean
    mm = re.search(r'public boolean is%s\(\)\s*\{\s*return ([^;]+);' % (name[0].upper() + name[1:]), sb)
    got = set(re.findall(r'"(\w+)"\.equals\(role\)', mm.group(1))) | ({'ADMIN'} if 'isAdmin()' in mm.group(1) else set())
    if name == 'admin': got = {'ADMIN'}
    if name in ('canPolicyAdmin', 'canRefundApprove'): got = {'ADMIN'} if 'isAdmin()' in mm.group(1) else got
    if got != expect: print('WARNING: SessionBean.%s roles %s differ from the table in role-matrix.py %s' % (name, sorted(got), sorted(expect)))

main = rd('ViewController/public_html/main.jspx')
flow_flag = {}
for tgt, flag in re.findall(r'shell\.show(\w+)\}"[^>]*?rendered="#\{sessionBean\.(\w+)\}"', main): flow_flag[tgt.lower()] = flag
frag_dir = 'ViewController/public_html/fragments'

# service permission per AM method, derived the same way as gen-trace.py (import it)
import importlib.util, io, contextlib
spec = importlib.util.spec_from_file_location('gt', os.path.join(ROOT, 'tools/qa/gen-trace.py'))
buf = io.StringIO()
with contextlib.redirect_stdout(buf): gt = importlib.util.module_from_spec(spec); spec.loader.exec_module(gt)
rows = [l.split('|')[1:-1] for l in open(os.path.join(ROOT, 'docs/modernization/WORKFLOW_TRACEABILITY.md'), encoding='utf-8').read().splitlines() if l.startswith('| ') and not l.startswith('| Flow') and not l.startswith('|---')]

sec_flag = {}
for fn in os.listdir(os.path.join(ROOT, frag_dir)):
    flow = fn[:-5]; t = rd(frag_dir + '/' + fn)
    for blk in re.split(r'<af:panelGroupLayout layout="vertical"', t)[1:]:
        flag = re.match(r'\s*rendered="#\{sessionBean\.(\w+)\}"', blk)
        for text, rflag in re.findall(r'<af:button text="([^"]+)" actionListener="[^"]*"(?: disabled="[^"]*")?(?: rendered="#\{sessionBean\.(\w+)\}")?', blk):
            sec_flag[(flow, text)] = (flag.group(1) if flag else None, rflag or None)
    root = re.search(r'rendered="#\{sessionBean\.(\w+)\}" id="root"', t)

problems = []; lines = []
for flow, text, binding, am, svc, perm, *_ in [[c.strip() for c in r] for r in rows]:
    if perm.startswith('(') or perm == '-' or 'ExportServlet' in am: continue
    need = set(re.findall(r'[A-Z_]{3,}', perm))
    fl = flow_flag.get(flow); sf, bf = sec_flag.get((flow, text), (None, None))
    for role in roles:
        visible = (fl is None or role in flags[fl]) and (sf is None or role in flags[sf]) and (bf is None or role in flags[bf])
        if visible and not (need & perms[role]):
            problems.append('%s / "%s": shown to %s but needs %s (role holds: %s)' % (flow, text, role, '/'.join(sorted(need)), 'none of them'))
print('roles: ' + ', '.join('%s=%d perms' % (r, len(perms[r])) for r in roles))
for p in sorted(set(problems)): print(' - ' + p)
print('%d offered-but-denied combinations' % len(set(problems)))
if '--strict' in sys.argv and problems: sys.exit(1)
