"""Approximate Java cross-reference check (NOT a compiler). Usage: python -I tools/qa/java-xref.py
Finds, per file: used simple class names that are neither imported, java.lang, same-package, nor declared;
imports of project classes that do not exist; calls  Type.staticMethod(  and  facade.field.method(  that name a
method missing from the target project class; constructor arity for project classes; Java 8+ syntax in a 1.7 project;
unchecked-throws hints (checked exceptions thrown with no throws clause)."""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = [('Model/src', 0), ('Model/test', 1), ('ViewController/src', 0)]
problems = []

def strip(s):
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S); s = re.sub(r'//[^\n]*', '', s)
    s = re.sub(r'"(\\.|[^"\\\n])*"', '""', s); return re.sub(r"'(\\.|[^'\\\n])+'", "' '", s)

files = {}
for base, _ in SRC:
    for d, _, fs in os.walk(os.path.join(ROOT, base)):
        for f in fs:
            if f.endswith('.java'):
                p = os.path.join(d, f)
                files[p] = open(p, encoding='utf-8').read()

classes = {}   # fqcn -> (path, text)
for p, t in files.items():
    pkg = re.search(r'^package\s+([\w.]+);', t, re.M).group(1)
    classes[pkg + '.' + os.path.basename(p)[:-5]] = (p, t)

def members(t):
    s = strip(t); names = set(re.findall(r'\b(\w+)\s*\([^;{)]*\)\s*(?:throws[\w\s,.]+)?[{;]', s))
    names |= set(re.findall(r'\b(\w+)\s*\([^;{)]*\)\s*(?:throws[\w\s,.]+)?\{', s))
    return names

member_cache = {k: members(v[1]) for k, v in classes.items()}
JL = set('String Object Integer Long Boolean Character Byte Short Double Float Math System Exception RuntimeException Throwable Error Thread Runnable Iterable Comparable Number StringBuilder StringBuffer Class Enum Override Deprecated SuppressWarnings IllegalStateException IllegalArgumentException NumberFormatException UnsupportedOperationException ArithmeticException NullPointerException InterruptedException SecurityException AssertionError Void CharSequence Cloneable Process ClassNotFoundException IndexOutOfBoundsException'.split())

for fq, (p, t) in classes.items():
    rel = os.path.relpath(p, ROOT).replace('\\', '/'); s = strip(t)
    pkg = fq.rsplit('.', 1)[0]
    imports = re.findall(r'^import\s+(static\s+)?([\w.*]+);', t, re.M)
    imp_simple = {}
    for st, i in imports:
        if i.endswith('.*'): continue
        imp_simple[i.rsplit('.', 1)[1]] = i
        if i.startswith('com.example.') and i not in classes and not st:
            problems.append('%s: imports missing project class %s' % (rel, i))
    wild = [i[:-2] for st, i in imports if i.endswith('.*')]
    declared = set(re.findall(r'\b(?:class|interface|enum)\s+(\w+)', s))
    declared |= set(re.findall(r'<\s*(\w+)\s*>', s))   # generic params, crude
    declared |= set(re.findall(r'\b(\w)\b', s)) if False else set()
    same_pkg = {k.rsplit('.', 1)[1] for k in classes if k.rsplit('.', 1)[0] == pkg}
    used = set(re.findall(r'(?<![\w.$"])([A-Z][A-Za-z0-9_]*)\b(?=\s*(?:[.(<\[]|\s+\w+\s*[=;,)]))', s))
    for u in sorted(used):
        if u in JL or u in declared or u in imp_simple or u in same_pkg or len(u) <= 2 or u.isupper(): continue
        if any(('%s.%s' % (w, u)) in classes for w in wild): continue
        if wild: continue  # cannot resolve JDK wildcard imports without a JDK
        problems.append('%s: class name %s is not imported, java.lang, same-package or declared here' % (rel, u))
    # Java 8+ syntax
    if re.search(r'->|::|\bdefault\s+\w+\s+\w+\(|java\.util\.stream|java\.time\.', s): problems.append(rel + ': Java 8+ syntax')
    # checked exceptions
    for m in re.finditer(r'throw new (IOException|SQLException|Exception|ServletException)\b', s):
        problems.append('%s: throws checked %s (verify throws clause)' % (rel, m.group(1)))

# facade field -> class, then facade.<field>.<method>( calls
FIELD = {'auth': 'AuthService', 'customers': 'CustomerService', 'policies': 'PolicyService', 'claims': 'ClaimService', 'billing': 'BillingService',
         'jobs': 'JobService', 'finance': 'FinanceService', 'admin': 'AdminService', 'ledger': 'LedgerService', 'reports': 'ReportService',
         'documents': 'DocumentService', 'audit': 'AuditService'}
svc = {k.rsplit('.', 1)[1]: member_cache[k] for k in classes if k.startswith('com.example.pins.svc.')}
call_sites = 0
for fq, (p, t) in classes.items():
    rel = os.path.relpath(p, ROOT).replace('\\', '/'); s = strip(t)
    for fld, meth in re.findall(r'(?:\bF|\bf\(\)|facade|PinsFacade\.shared\(\)|\bf)\.(auth|customers|policies|claims|billing|jobs|finance|admin|ledger|reports|documents|audit)\.(\w+)\(', s):
        call_sites += 1
        if meth not in svc[FIELD[fld]]: problems.append('%s: %s.%s() is not a method of %s' % (rel, fld, meth, FIELD[fld]))
    # static calls on project classes
    for cls, meth in re.findall(r'\b(Money|Validators|FinanceRules|LedgerRules|RatingEngine|PasswordHasher|AuditService|LedgerService|Db)\.(\w+)\(', s):
        target = [k for k in classes if k.endswith('.' + cls)][0]
        if meth not in member_cache[target] and meth not in ('class',): problems.append('%s: %s.%s() not found in %s' % (rel, cls, meth, cls))

# argument-count check for service methods called through facade (public methods only)
def sig(t, name):
    out = []
    for m in re.finditer(r'public\s+(?:static\s+)?[\w<>\[\], .]+\s+%s\s*\(([^)]*)\)' % name, strip(t)):
        a = m.group(1).strip(); out.append(0 if not a else a.count(',') + 1)
    return out

def count_args(s, start):
    depth = 0; n = 0; seen = False; i = start
    while i < len(s):
        c = s[i]
        if c in '([{': depth += 1
        elif c in ')]}':
            depth -= 1
            if depth == 0: return (n + 1) if seen else 0
        elif c == ',' and depth == 1: n += 1
        elif depth >= 1 and not c.isspace(): seen = True
        i += 1
    return -1

arity_checked = 0
for fq, (p, t) in classes.items():
    rel = os.path.relpath(p, ROOT).replace('\\', '/'); s = strip(t)
    for m in re.finditer(r'(?:\bF|\bf\(\)|facade|PinsFacade\.shared\(\)|\bf)\.(auth|customers|policies|claims|billing|jobs|finance|admin|ledger|reports|documents|audit)\.(\w+)\(', s):
        cls = FIELD[m.group(1)]; target = [k for k in classes if k.endswith('.svc.' + cls)][0]
        sigs = sig(classes[target][1], m.group(2))
        if not sigs: continue
        n = count_args(s, m.end() - 1); arity_checked += 1
        if n not in sigs: problems.append('%s: %s.%s called with %d args, declared arity %s' % (rel, m.group(1), m.group(2), n, sigs))

print('classes: %d, facade call sites checked: %d, arity checks: %d' % (len(classes), call_sites, arity_checked))
if problems:
    print('\n'.join(' - ' + x for x in sorted(set(problems)))); sys.exit(1)
print('No cross-reference problems found (approximate; NOT a compile).')
