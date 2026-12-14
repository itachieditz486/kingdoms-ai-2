#!/usr/bin/env python3
"""
Reads REAL class files from a mod JAR (pure Python, no dependencies, JAR is never extracted or modified) and
(1) checks every binding Kingdoms AI Bridge relies on, printing OK / MISMATCH / MISSING per binding, and
(2) dumps the true public signatures of the classes we still cannot bind safely (Wars, RoyalArmy, Hiring, ...).

  python3 scripts/inspect-uk.py path/to/UnstableKingdoms-1.0.53.jar            # writes uk-inspect-report.md
  python3 scripts/inspect-uk.py path/to/UnstableKingdoms-1.0.53.jar --strings   # also string constants (semantic hints)
  python3 scripts/inspect-uk.py path/to/UnstableKingdoms-1.0.53.jar --behavior  # also uk-behavior-report.md (what the methods DO)
  python3 scripts/inspect-uk.py path/to/UnstableKingdoms-1.0.53.jar --find emerald,pay,paid,trust,afford   # uk-find-report.md: where payment/trust logic lives
  python3 scripts/inspect-uk.py path/to/vexbot-3.1.15.jar --expect vexbot       # same check against VexBot

Send uk-inspect-report.md back: it contains only names/descriptors (and optionally string constants), no code.
"""
import struct, sys, zipfile, re, os

ALIAS = {  # intermediary -> Yarn names, only those confirmed from the supplied JARs/notes
    "class_3222": "ServerPlayerEntity", "class_243": "Vec3d", "class_1799": "ItemStack", "class_1309": "LivingEntity",
    "class_1282": "DamageSource", "class_3218": "ServerWorld", "class_1937": "World", "class_2960": "Identifier",
    "class_2338": "BlockPos", "class_1297": "Entity", "class_18": "PersistentState",
}

def parse(data):
    p = 8; n = struct.unpack('>H', data[p:p+2])[0]; p += 2; cp = [None]*n; i = 1
    while i < n:
        t = data[p]; p += 1
        if t == 1:
            l = struct.unpack('>H', data[p:p+2])[0]; cp[i] = data[p+2:p+2+l].decode('utf8', 'replace'); p += 2 + l
        elif t in (3, 4): p += 4
        elif t in (5, 6): p += 8; i += 1
        elif t in (7, 8, 16, 19, 20): cp[i] = ('r', struct.unpack('>H', data[p:p+2])[0]); p += 2
        elif t in (9, 10, 11, 12, 17, 18): p += 4
        elif t == 15: p += 3
        i += 1
    s = lambda k: cp[k] if isinstance(cp[k], str) else cp[cp[k][1]]
    acc, this, sup = struct.unpack('>HHH', data[p:p+6]); p += 6
    ic = struct.unpack('>H', data[p:p+2])[0]; p += 2 + 2*ic
    def attrs(p):
        c = struct.unpack('>H', data[p:p+2])[0]; p += 2
        for _ in range(c): p += 6 + struct.unpack('>I', data[p+2:p+6])[0]
        return p
    out = {"name": s(this).replace('/', '.'), "super": s(sup).replace('/', '.') if sup else None, "fields": [], "methods": [], "strings": []}
    for kind in ("fields", "methods"):
        c = struct.unpack('>H', data[p:p+2])[0]; p += 2
        for _ in range(c):
            a, ni, di = struct.unpack('>HHH', data[p:p+6]); p += 6
            out[kind].append({"flags": a, "name": s(ni), "desc": s(di)}); p = attrs(p)
    out["strings"] = sorted({x for x in cp if isinstance(x, str) and 3 <= len(x) <= 80 and re.fullmatch(r"[\w .:,'/#%+\-\[\]<>=!?@&*()]+", x)
                             and not x.startswith("(") and not x.startswith("L") and "/" not in x[:3]})
    return out

def pretty(desc):
    def one(d, i):
        arr = ""
        while d[i] == '[': arr += "[]"; i += 1
        if d[i] == 'L':
            j = d.index(';', i); name = d[i+1:j].split('/')[-1]; return ALIAS.get(name, name) + arr, j + 1
        return {"Z": "boolean", "B": "byte", "C": "char", "S": "short", "I": "int", "J": "long", "F": "float", "D": "double", "V": "void"}[d[i]] + arr, i + 1
    args = []; i = 1
    while desc[i] != ')': t, i = one(desc, i); args.append(t)
    ret, _ = one(desc, i + 1)
    return "(" + ", ".join(args) + ")", ret

def is_pub(m): return m["flags"] & 1
def is_static(m): return m["flags"] & 8

# (class simple name, method, exact parameter descriptor, expected return or None, who relies on it)
UK = [
 ("Bots", "isOurs", "(Ljava/lang/String;)", None, "UkBridge.isOurs"),
 ("Bots", "follow", "(Ljava/lang/String;Ljava/lang/String;)", None, "UkBridge.follow"),
 ("Bots", "attack", "(Ljava/lang/String;Ljava/lang/String;)", None, "UkBridge.attack"),
 ("VexBotBridge", "walkTo", "(Ljava/lang/String;Lnet/minecraft/class_243;Ljava/lang/String;)", "Z", "UkBridge.walkTo"),
 ("VexBotBridge", "walking", "(Ljava/lang/String;)", "Z", "UkBridge.walking"),
 ("VexBotBridge", "stopWalking", "(Ljava/lang/String;)", "V", "UkBridge.stopWalking"),
 ("VexBotBridge", "bot", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)", "Lnet/minecraft/class_3222;", "UkBridge.bot"),
 ("Places", "byName", "(Ljava/lang/String;)", None, "UkBridge.resolvePlace (return shape is probed at runtime)"),
 ("Places", "nearestName", "(DD)", None, "UkBridge.nearestName"),
 ("RoyalArmy", "ours", "(Ljava/lang/String;)", "Z", "UkSystems.royalArmyMember (only binds on exactly this)"),
]
VEX = [
 ("VexBotApi", "listBots", "()", "Ljava/util/List;", "VexBridge.listBots"),
 ("VexBotApi", "resolveBot", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)", "Lnet/minecraft/class_3222;", "VexBridge.resolve"),
 ("VexBotApi", "isBot", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)", "Z", "VexBridge.isBot"),
 ("VexBotApi", "hunt", "(Ljava/lang/String;Ljava/lang/String;)", "Z", "VexBridge.hunt"),
 ("VexBotApi", "lookAt", "(Ljava/lang/String;Ljava/lang/String;)", "V", "VexBridge.lookAt"),
 ("VexBotApi", "clearLookAt", "(Ljava/lang/String;)", "V", "VexBridge.clearLookAt"),
 ("KitManager", "list", "(Lnet/minecraft/server/MinecraftServer;)", "Ljava/util/List;", "KitBridge.names"),
 ("KitManager", "exists", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)", "Z", "KitBridge.exists"),
 ("KitManager", "load", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)", "[Lnet/minecraft/class_1799;", "KitBridge.items"),
 ("KitManager", "give", "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/class_3222;Ljava/lang/String;)", "Z", "KitBridge.give"),
]
DUMP = ["Wars", "RoyalArmy", "Hiring", "Bots", "Bots$Info", "VexBotBridge", "Places", "Jobs", "Wanderers", "Crowds", "Guards", "Memory", "Npcs", "Npcs$Npc", "Living",
        "Npcs$Kind", "Npcs$Store", "Bots$Role", "Wars$Side", "Faction", "Factions", "Bases", "Bases$Plan", "Site", "Places$Place", "RoyalArmy$Recruiter", "Living$Ev", "WorldState", "KingdomBook"]


# ------------------------------------------------------------------------------------------------
# Behaviour scanner: what a method actually DOES, from its bytecode (calls, field access, string
# literals, allocations, branching). Signatures alone do not prove behaviour; this is the evidence.
# ------------------------------------------------------------------------------------------------
def parse_full(data):
    p = 8; n = struct.unpack('>H', data[p:p+2])[0]; p += 2; cp = [None]*n; i = 1
    while i < n:
        t = data[p]; p += 1
        if t == 1:
            l = struct.unpack('>H', data[p:p+2])[0]; cp[i] = ('u', data[p+2:p+2+l].decode('utf8', 'replace')); p += 2 + l
        elif t in (3, 4): cp[i] = ('n',); p += 4
        elif t in (5, 6): cp[i] = ('n',); p += 8; i += 1
        elif t == 7: cp[i] = ('c', struct.unpack('>H', data[p:p+2])[0]); p += 2
        elif t == 8: cp[i] = ('s', struct.unpack('>H', data[p:p+2])[0]); p += 2
        elif t in (16, 19, 20): cp[i] = ('o',); p += 2
        elif t in (9, 10, 11): cp[i] = ('ref', t) + struct.unpack('>HH', data[p:p+4]); p += 4
        elif t == 12: cp[i] = ('nt',) + struct.unpack('>HH', data[p:p+4]); p += 4
        elif t in (17, 18): cp[i] = ('dyn',) + struct.unpack('>HH', data[p:p+4]); p += 4
        elif t == 15: cp[i] = ('o',); p += 3
        i += 1
    u = lambda k: cp[k][1]
    cname = lambda k: u(cp[k][1]).replace('/', '.')
    acc, this, sup = struct.unpack('>HHH', data[p:p+6]); p += 6
    ic = struct.unpack('>H', data[p:p+2])[0]; p += 2 + 2*ic
    def skip_attrs(p):
        c = struct.unpack('>H', data[p:p+2])[0]; p += 2
        for _ in range(c): p += 6 + struct.unpack('>I', data[p+2:p+6])[0]
        return p
    c = struct.unpack('>H', data[p:p+2])[0]; p += 2
    for _ in range(c): p += 6; p = skip_attrs(p)
    methods = []
    c = struct.unpack('>H', data[p:p+2])[0]; p += 2
    for _ in range(c):
        a, ni, di = struct.unpack('>HHH', data[p:p+6]); p += 6
        ac = struct.unpack('>H', data[p:p+2])[0]; p += 2; code = None; exc = 0
        for _ in range(ac):
            an = u(struct.unpack('>H', data[p:p+2])[0]); ln = struct.unpack('>I', data[p+2:p+6])[0]
            if an == "Code":
                q = p + 6 + 4; cl = struct.unpack('>I', data[q:q+4])[0]; code = data[q+4:q+4+cl]
                exc = struct.unpack('>H', data[q+4+cl:q+6+cl])[0]
            p += 6 + ln
        methods.append({"flags": a, "name": u(ni), "desc": u(di), "code": code, "exc": exc})
    return {"name": cname(this), "cp": cp, "u": u, "cname": cname, "methods": methods}

_FIXED = {0x10: 1, 0x11: 2, 0x12: 1, 0x13: 2, 0x14: 2, 0x84: 2, 0xbc: 1, 0xbd: 2, 0xc0: 2, 0xc1: 2, 0xc5: 3, 0xc8: 4, 0xc9: 4, 0xb9: 4, 0xba: 4, 0xbb: 2}
for _o in list(range(0x15, 0x1a)) + list(range(0x36, 0x3b)) + [0xa9]: _FIXED[_o] = 1
for _o in list(range(0x99, 0xa9)) + [0xc6, 0xc7] + list(range(0xb2, 0xb9)): _FIXED[_o] = 2

def scan(cls, m):
    code = m["code"]; cp = cls["cp"]; u = cls["u"]
    out = {"calls": [], "fields": [], "strings": [], "new": [], "instr": 0, "branches": 0, "indy": 0, "throws": 0}
    def short(k):
        e = cp[k]
        if e[0] != 'ref': return None
        cn = cls["cname"](e[2]).split('.')[-1]; nt = cp[e[3]]
        return cn + "." + u(nt[1]), u(nt[2]), e[1]
    seen = set()
    def add(lst, v):
        if v not in seen or lst is out["strings"]:
            if v not in lst: lst.append(v)
        seen.add(v)
    i = 0; L = len(code)
    while i < L:
        op = code[i]; out["instr"] += 1; arg = i + 1
        if op in (0x99, 0x9a, 0x9b, 0x9c, 0x9d, 0x9e, 0x9f, 0xa0, 0xa1, 0xa2, 0xa3, 0xa4, 0xa5, 0xa6, 0xc6, 0xc7, 0xaa, 0xab): out["branches"] += 1
        if op == 0xbf: out["throws"] += 1
        if op == 0xc4:   # wide
            i += 6 if code[i+1] == 0x84 else 4; continue
        if op == 0xaa:   # tableswitch
            j = (i + 4) & ~3; lo, hi = struct.unpack('>ii', code[j+4:j+12]); i = j + 12 + 4*(hi - lo + 1); continue
        if op == 0xab:   # lookupswitch
            j = (i + 4) & ~3; npairs = struct.unpack('>i', code[j+4:j+8])[0]; i = j + 8 + 8*npairs; continue
        if op in (0x12, 0x13):
            k = code[arg] if op == 0x12 else struct.unpack('>H', code[arg:arg+2])[0]
            if cp[k] and cp[k][0] == 's': add(out["strings"], u(cp[k][1]))
        elif op in (0xb2, 0xb3, 0xb4, 0xb5):
            k = struct.unpack('>H', code[arg:arg+2])[0]; r = short(k)
            if r: add(out["fields"], ("get " if op in (0xb2, 0xb4) else "set ") + r[0] + " : " + r[1])
        elif op in (0xb6, 0xb7, 0xb8, 0xb9):
            k = struct.unpack('>H', code[arg:arg+2])[0]; r = short(k)
            if r: add(out["calls"], r[0] + r[1])
        elif op == 0xba: out["indy"] += 1
        elif op == 0xbb:
            k = struct.unpack('>H', code[arg:arg+2])[0]; add(out["new"], cls["cname"](k))
        i += 1 + _FIXED.get(op, 0)
    return out

BEHAVIOUR = {
 "Hiring": "*", "Memory": "*",
 "RoyalArmy": {"action", "ours", "points", "reserve", "factionName", "open", "joined", "welcome", "blow", "botDied"},
 "Wars": {"callBattle", "start", "owner", "holder", "hit", "siege", "nearestContestedFor", "botDied", "townName", "battle"},
 "Npcs": {"get", "talk", "defend", "choose", "picked", "reward", "level", "roleOf", "store", "crewKill"},
 "Bots": {"follow", "attack", "isOurs", "get", "findKit", "spawn", "despawn"},
 "VexBotBridge": {"walkTo", "walking", "attack", "hunt", "bot", "stopWalking", "giveKit"},
}

def behaviour_report(z):
    rep = ["# Behaviour report (from bytecode)", "",
           "For each method: what it calls, which fields it reads/writes, string literals, objects it creates.",
           "Short methods with few branches are the easiest to trust; long ones need a human look.", ""]
    for n in sorted(z.namelist()):
        if not n.endswith(".class") or "/unstablekingdoms/" not in n: continue
        simple = n[:-6].split('/')[-1]
        if simple not in BEHAVIOUR: continue
        try: cls = parse_full(z.read(n))
        except Exception as e: rep.append(f"(could not parse {n}: {e})"); continue
        rep.append(f"## {cls['name']}")
        for m in sorted(cls["methods"], key=lambda m: m["name"]):
            if not (m["flags"] & 1) or m["code"] is None or m["name"] == "<clinit>": continue
            want = BEHAVIOUR[simple]
            if want != "*" and m["name"] not in want: continue
            a, r = pretty(m["desc"]); sc = scan(cls, m)
            rep.append(f"### {'static ' if m['flags'] & 8 else ''}{r} {m['name']}{a}")
            rep.append(f"- size: {sc['instr']} instructions, {sc['branches']} branches, {sc['throws']} throws, {sc['indy']} lambdas/concats, {m['exc']} try-blocks")
            if sc["calls"]: rep.append("- calls: " + "; ".join(sc["calls"][:40]) + (" ..." if len(sc["calls"]) > 40 else ""))
            if sc["fields"]: rep.append("- fields: " + "; ".join(sc["fields"][:30]))
            if sc["new"]: rep.append("- creates: " + ", ".join(sc["new"][:15]))
            if sc["strings"]: rep.append("- strings: " + " | ".join(repr(x) for x in sc["strings"][:40]))
            rep.append("")
    return rep

def find_report(z, terms):
    """Search EVERY class: string literals, method names and field names containing any term (case-insensitive). For each hit method
    show its other strings, what it calls and which fields it touches, so payment / trust logic can be located and read."""
    terms = [t.strip().lower() for t in terms if t.strip()]
    rep = ["# Search report: " + ", ".join(terms), "",
           "Each entry is a method whose strings, name or fields mention a search term. 'say' = text literals it can produce; 'calls' = methods it invokes.", ""]
    hits = 0
    for n in sorted(z.namelist()):
        if not n.endswith(".class"): continue
        try: cls = parse_full(z.read(n))
        except Exception: continue
        block = []
        for m in cls["methods"]:
            if m["code"] is None: continue
            sc = scan(cls, m)
            matched = [x for x in sc["strings"] if any(t in x.lower() for t in terms)]
            byname = any(t in m["name"].lower() for t in terms)
            byfield = [f for f in sc["fields"] if any(t in f.lower() for t in terms)]
            if not (matched or byname or byfield): continue
            a, r = pretty(m["desc"]); hits += 1
            block.append(f"### {'static ' if m['flags'] & 8 else ''}{r} {m['name']}{a}  [{sc['instr']} instr, {sc['branches']} branches]")
            if matched: block.append("- matching text: " + " | ".join(repr(x) for x in matched[:20]))
            if sc["strings"]: block.append("- all text it can say: " + " | ".join(repr(x) for x in sc["strings"][:40]))
            if byfield: block.append("- matching fields: " + "; ".join(byfield[:10]))
            if sc["calls"]: block.append("- calls: " + "; ".join(sc["calls"][:40]) + (" ..." if len(sc["calls"]) > 40 else ""))
            if sc["fields"]: block.append("- fields: " + "; ".join(sc["fields"][:25]))
            block.append("")
        if block: rep.append("## " + cls["name"]); rep += block
    rep.insert(3, f"{hits} method(s) matched.")
    return rep

def main():
    if len(sys.argv) < 2: print(__doc__); sys.exit(2)
    jar = sys.argv[1]; want_strings = "--strings" in sys.argv
    expect = VEX if "--expect" in sys.argv and sys.argv[sys.argv.index("--expect") + 1] == "vexbot" else UK
    z = zipfile.ZipFile(jar); classes = {}
    for n in z.namelist():
        if n.endswith(".class"):
            try: c = parse(z.read(n))
            except Exception: continue
            classes[c["name"]] = c
    by_simple = {}
    for full, c in classes.items(): by_simple.setdefault(full.split('.')[-1], []).append(c)
    rep = ["# Inspection report for " + os.path.basename(jar), "", f"{len(classes)} classes read.", "", "## Binding check", ""]
    bad = 0
    for cls, meth, params, ret, who in expect:
        cands = by_simple.get(cls, [])
        if not cands:
            rep.append(f"- MISSING  class {cls}  ({who})"); bad += 1; continue
        ok = False; seen = []
        for c in cands:
            for m in c["methods"]:
                if m["name"] != meth: continue
                seen.append(f'{c["name"]}.{m["name"]}{m["desc"]} {"public" if is_pub(m) else "NON-PUBLIC"} {"static" if is_static(m) else "INSTANCE"}')
                if m["desc"].startswith(params) and is_pub(m) and is_static(m):
                    r = m["desc"][len(params):]
                    ok = True
                    note = "" if ret is None or r == ret else f"   <-- RETURN TYPE DIFFERS: expected {ret}, real {r}"
                    if note: bad += 1
                    rep.append(f"- {'OK      ' if not note else 'MISMATCH'} {cls}.{meth}{pretty(m['desc'])[0]} -> {pretty(m['desc'])[1]}  ({who}){note}")
        if not ok:
            if True:
                rep.append(f"- {'MISMATCH' if seen else 'MISSING '} {cls}.{meth}{params}...  ({who})  real: {seen or 'no such method'}"); bad += 1
    rep += ["", f"**{bad} problem(s)**" if bad else "**All checked bindings match.**", "", "## Signatures of systems that are not bound yet", ""]
    for name in DUMP:
        for c in by_simple.get(name, []):
            rep.append(f"### {c['name']}  (extends {c['super']})")
            for f in c["fields"]:
                if is_pub(f): rep.append(f"- field {'static ' if is_static(f) else ''}{pretty('()' + f['desc'])[1]} {f['name']}")
            for m in sorted(c["methods"], key=lambda m: m["name"]):
                if is_pub(m) and m["name"] not in ("<clinit>",):
                    a, r = pretty(m["desc"]); rep.append(f"- {'static ' if is_static(m) else ''}{r} {m['name']}{a}")
            if want_strings and name in ("Wars", "RoyalArmy", "Hiring"): rep.append("- string constants: " + "; ".join(c["strings"][:60]))
            rep.append("")
    out = "uk-inspect-report.md"; open(out, "w", encoding="utf-8").write("\n".join(rep))
    if "--find" in sys.argv:
        terms = sys.argv[sys.argv.index("--find") + 1].split(",")
        fr = find_report(z, terms)
        open("uk-find-report.md", "w", encoding="utf-8").write("\n".join(fr))
        print(f"Search report written to uk-find-report.md ({fr[3]})")
    if "--behavior" in sys.argv:
        open("uk-behavior-report.md", "w", encoding="utf-8").write("\n".join(behaviour_report(z)))
        print("Behaviour report written to uk-behavior-report.md")
    print("\n".join(l for l in rep[:rep.index('## Signatures of systems that are not bound yet')]))
    print(f"\nFull report written to {out}"); sys.exit(1 if bad else 0)
main()
