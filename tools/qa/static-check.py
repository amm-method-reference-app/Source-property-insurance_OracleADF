"""Source-level consistency checks. Does NOT compile or run anything. Usage: python -I tools/qa/static-check.py
Checks: XML well-formedness, brace balance, SQL tables vs schema, permissions vs seed, AM interface vs impl vs XML,
page-def bindings vs AM/VO, fragment EL vs bindings/beans, task-flow/cpx wiring, core->ADF dependency leaks."""
import os, re, sys, xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
problems = []; notes = []

def rd(p):
    with open(os.path.join(ROOT, p), encoding='utf-8', errors='replace') as f:
        return f.read()

def walk(sub, exts):
    out = []
    for d, _, fs in os.walk(os.path.join(ROOT, sub)):
        for f in fs:
            if f.endswith(exts):
                out.append(os.path.relpath(os.path.join(d, f), ROOT).replace('\\', '/'))
    return sorted(out)

def bad(msg): problems.append(msg)

# 1. XML well-formedness
xml_files = [p for sub in ('Model', 'ViewController', '.adf') for p in walk(sub, ('.xml', '.xcfg', '.cpx', '.jpx', '.jpr', '.jws', '.jspx', '.jsff', '.dcx'))] + ['PinsApp.jws', 'build.xml']
for p in xml_files:
    try: ET.parse(os.path.join(ROOT, p))
    except Exception as e: bad('XML not well-formed: %s (%s)' % (p, e))
notes.append('xml files parsed: %d' % len(xml_files))

# 2. Java brace/paren balance (strings and chars stripped)
def strip_java(s):
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = re.sub(r'//[^\n]*', '', s)
    s = re.sub(r'"(\\.|[^"\\\n])*"', '""', s)
    s = re.sub(r"'(\\.|[^'\\\n])+'", "' '", s)
    return s
java = walk('Model/src', ('.java',)) + walk('Model/test', ('.java',)) + walk('ViewController/src', ('.java',))
for p in java:
    s = strip_java(rd(p))
    for a, b in ('{}', '()', '[]'):
        if s.count(a) != s.count(b): bad('unbalanced %s%s in %s (%d/%d)' % (a, b, p, s.count(a), s.count(b)))
    pkg = re.search(r'^package\s+([\w.]+);', rd(p), re.M)
    exp = os.path.dirname(p).replace('Model/src/', '').replace('Model/test/', '').replace('ViewController/src/', '').replace('/', '.')
    if not pkg or pkg.group(1) != exp: bad('package/dir mismatch: ' + p)
notes.append('java files: %d' % len(java))

# 3. Core code must not depend on ADF BC / view layers
for p in java:
    if p.startswith('Model/src/com/example/pins/model/') or p.startswith('ViewController') or p.startswith('Model/test'): continue
    t = rd(p)
    if re.search(r'import\s+(oracle\.|javax\.faces|org\.apache\.myfaces|javax\.servlet|com\.example\.pins\.model)', t):
        bad('core class imports ADF/JSF/servlet/model layer: ' + p)

# 4. Tables used in Java vs schema
schema = rd('db/01_schema.sql')
tables = set(t.lower() for t in re.findall(r'CREATE TABLE\s+(pins_\w+)', schema, re.I))
used = set()
for p in java + walk('Model/src', ('.xml',)) + ['db/02_seed.sql', 'db/03_reset.sql']:
    used |= set(t.lower() for t in re.findall(r'\b(pins_[a-z_]+)\b', rd(p), re.I))
used -= {'pins_seq'}
used = set(u for u in used if not re.match(r'pins_(db_|demo_|test_|batch_)', u) and u != 'pins_db_')
for t in sorted(used - tables):
    if t not in ('pins_demo_marker',): bad('table referenced but not in schema: ' + t)
notes.append('schema tables: %d, referenced: %d' % (len(tables), len(used & tables)))
reset = rd('db/03_reset.sql').lower()
for t in sorted(tables):
    if t != 'pins_marker' and t not in reset: bad('table not cleared by reset script: ' + t)

# 5. Permissions required in code vs seeded
seed = rd('db/02_seed.sql')
req = set()
for p in walk('Model/src', ('.java',)):
    req |= set(re.findall(r'(?:require|check)\([^"\n]*"([A-Z_]+)"', rd(p)))
    req |= set(re.findall(r'rows\(token, "([A-Z_]+)"', rd(p)))
for perm in sorted(req):
    if "'%s'" % perm not in seed: bad('permission required in code but never seeded: ' + perm)
notes.append('permissions required: %d' % len(req))

# 6. Application module: XML methods vs interface vs impl
am_xml = rd('Model/src/com/example/pins/model/services/PinsAppModule.xml')
xml_methods = set(re.findall(r'<Method\s+Name="(\w+)"', am_xml))
iface = rd('Model/src/com/example/pins/model/services/common/PinsAppModule.java')
impl = rd('Model/src/com/example/pins/model/services/PinsAppModuleImpl.java')
if_methods = set(re.findall(r'^\s*(?:[\w<>\[\], ]+)\s+(\w+)\([^)]*\)\s*;', iface, re.M)) - {'}'}
impl_methods = set(re.findall(r'public\s+[\w<>\[\], .]+\s+(\w+)\(', impl))
for m in sorted(xml_methods - if_methods): bad('AM XML method missing from client interface: ' + m)
for m in sorted(if_methods - impl_methods): bad('AM interface method missing from impl: ' + m)
for m in sorted(if_methods - xml_methods): bad('AM interface method not exported in PinsAppModule.xml: ' + m)
notes.append('AM client methods: %d' % len(xml_methods))
# 6b. signatures: XML parameter list == interface parameter list == impl parameter list (types and names, in order)
def norm(s): return re.sub(r'\s+', ' ', s.replace('java.lang.', '')).strip()
sig_if = {m.group(2): (m.group(1), norm(m.group(3))) for m in re.finditer(r'^\s*([\w.\[\]<>]+)\s+(\w+)\(([^)]*)\)\s*;', iface, re.M)}
sig_im = {m.group(2): (m.group(1), norm(m.group(3))) for m in re.finditer(r'public\s+([\w.\[\]<>]+)\s+(\w+)\(([^)]*)\)\s*\{', impl)}
for m in re.finditer(r'<Method\s+Name="(\w+)"[^>]*>(.*?)</Method>', am_xml, re.S):
    want = ', '.join('%s %s' % (t, n) for n, t in re.findall(r'<Parameter\s+Name="(\w+)"\s+Type="([\w.\[\]]+)"', m.group(2)))
    ret = re.search(r'<Return\s+Type="([\w.\[\]]+)"', m.group(2)); ret = ret.group(1) if ret else 'void'
    for label, tab in (('interface', sig_if), ('impl', sig_im)):
        got = tab.get(m.group(1))
        if got and got != (ret.replace('java.lang.', ''), want.replace('java.lang.', '')): bad('AM signature differs (xml vs %s) for %s: xml=%s(%s) %s=%s(%s)' % (label, m.group(1), ret, want, label, got[0], got[1]))
usages = dict(re.findall(r'<ViewUsage\s+Name="(\w+)"\s+ViewObjectName="([\w.]+)"', am_xml))
for n, vo in usages.items():
    path = 'Model/src/' + vo.replace('.', '/') + '.xml'
    if not os.path.exists(os.path.join(ROOT, path)): bad('ViewUsage %s -> missing VO file %s' % (n, path))
for p in walk('Model/src/com/example/pins/model/views', ('.xml',)):
    t = rd(p)
    if not re.search(r"NVL\(:Authorized,\s*'N'\)\s*=\s*'Y'", t): bad('VO lacks Authorized guard: ' + p)
notes.append('view usages: %d' % len(usages))

# 7. Page definitions vs AM / VO and DataBindings.cpx
cpx = rd('ViewController/src/com/example/pins/view/DataBindings.cpx')
pdefs = walk('ViewController/src/com/example/pins/view/pageDefs', ('.xml',))
bound_methods = set()
for p in pdefs:
    t = rd(p)
    for m in re.findall(r'MethodName="(\w+)"', t):
        bound_methods.add(m)
        if m not in xml_methods: bad('%s binds unknown AM method %s' % (p, m))
    for it in re.findall(r'<iterator[^>]*Binds="(\w+)"', t):
        if it not in usages: bad('%s iterator binds unknown ViewUsage %s' % (p, it))
    for ref in re.findall(r'<(?:pageDefinition|page)[^>]*id="([\w.]+)"', t): pass
for pid in re.findall(r'path="([\w.]+)"', cpx):
    if not os.path.exists(os.path.join(ROOT, 'ViewController/src/' + pid.replace('.', '/') + '.xml')): bad('cpx path without page def: ' + pid)
notes.append('page defs: %d, AM methods bound: %d' % (len(pdefs), len(bound_methods)))

# 8. Fragments: bindings.X used must exist in the matching page def; bean references must exist
bean_classes = {'sessionBean': 'SessionBean', 'shellBean': 'ShellBean', 'form': 'FormBean'}
frags = walk('ViewController/public_html', ('.jsff', '.jspx'))
for p in frags:
    t = rd(p)
    for b in set(re.findall(r'#\{bindings\.(\w+)', t)):
        if b in ('', ): continue
        base = os.path.basename(p).rsplit('.', 1)[0]
        cand = [d for d in pdefs if os.path.basename(d).lower().startswith(base.lower())]
        txt = ''.join(rd(d) for d in cand) if cand else ''.join(rd(d) for d in pdefs)
        if not re.search(r'id="%s(\.\w+)?"' % re.escape(b), txt) and not re.search(r'id="%s"' % re.escape(b), txt):
            bad('%s uses bindings.%s not defined in a page definition' % (p, b))
sb = rd('ViewController/src/com/example/pins/view/SessionBean.java'); shb = rd('ViewController/src/com/example/pins/view/ShellBean.java')
for p in frags:
    for prop in set(re.findall(r'#\{sessionBean\.(\w+)', rd(p))):
        getter = 'get' + prop[0].upper() + prop[1:]; isg = 'is' + prop[0].upper() + prop[1:]
        if not re.search(r'\b(%s|%s|%s)\s*\(' % (getter, isg, re.escape(prop)), sb): bad('%s: sessionBean.%s has no matching method' % (p, prop))
    for prop in set(re.findall(r'#\{shellBean\.(\w+)', rd(p))):
        getter = 'get' + prop[0].upper() + prop[1:]
        if not re.search(r'\b(%s|is%s|%s)\s*\(' % (getter, prop[0].upper() + prop[1:], re.escape(prop)), shb): bad('%s: shellBean.%s has no matching method' % (p, prop))
    for meth in set(re.findall(r'(?:action|actionListener)="#\{(\w+)\.(\w+)\}"', rd(p))):
        cls = {'sessionBean': sb, 'shellBean': shb}.get(meth[0])
        if cls is not None and not re.search(r'\b%s\s*\(' % meth[1], cls): bad('%s: %s.%s() not found' % (p, meth[0], meth[1]))
notes.append('pages/fragments scanned: %d' % len(frags))

# 9. Task flows exist and are registered
flows = walk('ViewController/public_html/WEB-INF/flows', ('.xml',))
shell = rd('ViewController/src/com/example/pins/view/ShellBean.java')
for fl in flows:
    fid = os.path.basename(fl).replace('.xml', '')
    if fid not in shell and fid.replace('-flow', '') not in shell.lower(): bad('task flow not referenced by ShellBean: ' + fid)
    for view in re.findall(r'<(?:page|view)>(/[^<]+)</', rd(fl)) + re.findall(r'<page>([^<]+)</page>', rd(fl)):
        if view.startswith('/') and not os.path.exists(os.path.join(ROOT, 'ViewController/public_html' + view)): bad('%s references missing view %s' % (fl, view))
notes.append('task flows: %d' % len(flows))

# 10. web.xml class references exist
web = rd('ViewController/public_html/WEB-INF/web.xml')
for cls in set(re.findall(r'<(?:filter-class|servlet-class|listener-class)>([\w.]+)</', web)):
    if cls.startswith('com.example'):
        if not os.path.exists(os.path.join(ROOT, 'ViewController/src/' + cls.replace('.', '/') + '.java')): bad('web.xml class missing: ' + cls)

# 11. Tests: no hard-coded seeded ids in integration tests, no DB assumptions
for p in walk('Model/test', ('.java',)):
    t = rd(p)
    if p.endswith('IntegrationTest.java') and re.search(r'\.(find|pay|settle|close|bind|activate|cancel)\([^)]*,\s*\d+L?\s*[,)]', t) and 'pay(agent.token, 1, 100)' not in t:
        notes.append('check literal ids in ' + p)

# 12. EL managed-bean names must be registered (adfc-config.xml, task flows, faces-config.xml) or be a known scope/object
beans = set()
for f in ['ViewController/public_html/WEB-INF/adfc-config.xml', 'ViewController/public_html/WEB-INF/faces-config.xml'] + walk('ViewController/public_html/WEB-INF/flows', ('.xml',)):
    beans |= set(re.findall(r'<managed-bean-name>(\w+)</managed-bean-name>', rd(f)))
KNOWN = {'bindings', 'pageFlowScope', 'sessionScope', 'requestScope', 'viewScope', 'applicationScope', 'backingBeanScope', 'row', 'facesContext', 'param', 'initParam', 'securityContext', 'adfFacesContext'}
for p in walk('ViewController', ('.jspx', '.jsff', '.xml', '.cpx')):
    for name in set(re.findall(r'[#$]\{!?\s*(\w+)[.\[}]', rd(p))):
        if name not in beans and name not in KNOWN: bad('%s: EL root "%s" is not a registered managed bean or known scope' % (p, name))
for name in beans:
    cls = None
    for f in ['ViewController/public_html/WEB-INF/adfc-config.xml'] + walk('ViewController/public_html/WEB-INF/flows', ('.xml',)):
        m = re.search(r'<managed-bean-name>%s</managed-bean-name>\s*<managed-bean-class>([\w.]+)</managed-bean-class>' % name, rd(f))
        if m: cls = m.group(1)
    if cls and not os.path.exists(os.path.join(ROOT, 'ViewController/src/' + cls.replace('.', '/') + '.java')): bad('managed bean %s -> missing class %s' % (name, cls))
    if cls and 'implements Serializable' not in rd('ViewController/src/' + cls.replace('.', '/') + '.java') and name != 'x': bad('managed bean %s (%s) is session/pageFlow scoped but not Serializable' % (name, cls))
notes.append('managed beans: %s' % ', '.join(sorted(beans)))
# SessionGuardFilter looks up the session attribute by bean name
if '"sessionBean"' in rd('ViewController/src/com/example/pins/view/SessionGuardFilter.java') and 'sessionBean' not in beans: bad('SessionGuardFilter/ExportServlet read session attribute sessionBean, which is not a registered bean')

# 13. web.xml internal consistency: mappings reference declared filters/servlets; servlet-class/filter-class exist or are known platform classes
names_f = set(re.findall(r'<filter-name>([^<]+)</filter-name>\s*<filter-class>', web)); names_s = set(re.findall(r'<servlet-name>([^<]+)</servlet-name>\s*<servlet-class>', web))
for n in set(re.findall(r'<filter-mapping><filter-name>([^<]+)</filter-name>', web)):
    if n not in names_f: bad('web.xml: filter-mapping for undeclared filter ' + n)
for n in set(re.findall(r'<servlet-mapping><servlet-name>([^<]+)</servlet-name>', web)) | set(re.findall(r'</filter-name><servlet-name>([^<]+)</servlet-name>', web)):
    if n not in names_s: bad('web.xml: mapping for undeclared servlet ' + n)
for wf in re.findall(r'<welcome-file>([^<]+)</welcome-file>', web):
    if not os.path.exists(os.path.join(ROOT, 'ViewController/public_html/' + wf)): bad('web.xml: welcome file does not exist: ' + wf)
cpxname = re.search(r'<param-name>CpxFileName</param-name>\s*<param-value>([\w.]+)</param-value>', web)
if cpxname and not os.path.exists(os.path.join(ROOT, 'ViewController/src/' + cpxname.group(1).replace('.', '/') + '.cpx')): bad('web.xml CpxFileName does not point to an existing .cpx')

# 14. every task flow: page fragment exists, its default activity is a declared view, ShellBean id format matches the flow file name and id
for fl in flows:
    t = rd(fl); fid = os.path.basename(fl)[:-4]
    if 'task-flow-definition id="%s"' % fid not in t: bad('task flow id differs from file name: ' + fl)
    da = re.search(r'<default-activity>(\w+)</default-activity>', t)
    if not da or not re.search(r'<view id="%s">' % da.group(1), t): bad('default activity is not a declared view: ' + fl)
mp = rd('ViewController/src/com/example/pins/view/pageDefs/mainPageDef.xml')
if '${shell.dynamicTaskFlowId}' not in mp: bad('mainPageDef taskFlow binding does not use ${shell.dynamicTaskFlowId}')
print('\n'.join('note: ' + n for n in notes))
if problems:
    print('\nPROBLEMS (%d):' % len(problems)); print('\n'.join(' - ' + p for p in problems)); sys.exit(1)
print('\nNo problems found by the static checks (this is NOT a compile).')
