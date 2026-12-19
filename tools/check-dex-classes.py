#!/usr/bin/env python3
"""Checks an APK's dex for classes whose superclass or interface is not shipped.

A class that is in the dex but whose parent is missing fails to load with NoClassDefFoundError naming the
CHILD, which reads like the child is missing. That is exactly how the text reader died twice: the class was
there, its parent was not. This walks every class the dex defines and checks its superclass and interfaces
against the classes the dex defines plus the classes android.jar provides.

    tools/check-dex-classes.py <apk> [android.jar]
Exits 1 and prints each missing parent when anything is missing.
"""
import re, subprocess, sys, tempfile, zipfile, os

apk = sys.argv[1]
android_jar = sys.argv[2] if len(sys.argv) > 2 else "/tmp/sdk/android-35/android.jar"
dexdump = "/tmp/sdk/android-14/dexdump"

tmp = tempfile.mkdtemp()
dexes = []
with zipfile.ZipFile(apk) as z:
    for n in z.namelist():
        if re.match(r"classes\d*\.dex$", n):
            p = os.path.join(tmp, n)
            open(p, "wb").write(z.read(n))
            dexes.append(p)

defined, parents = set(), {}
for dex in dexes:
    out = subprocess.run([dexdump, dex], capture_output=True).stdout.decode("utf-8", "replace")
    cur = None
    in_interfaces = False
    for line in out.splitlines():
        m = re.search(r"Class descriptor\s*:\s*'(L[^']+;)'", line)
        if m:
            cur = m.group(1)
            defined.add(cur)
            in_interfaces = False
            continue
        m = re.search(r"Superclass\s*:\s*'(L[^']+;)'", line)
        if m and cur:
            parents.setdefault(cur, []).append(m.group(1))
            continue
        if re.search(r"^\s*Interfaces\s*-", line):
            in_interfaces = True
            continue
        if in_interfaces:
            m = re.search(r"^\s*#\d+\s*:\s*'(L[^']+;)'", line)
            if m and cur:
                parents.setdefault(cur, []).append(m.group(1))
                continue
            if re.match(r"^\s*(Static fields|Instance fields|Direct methods|Virtual methods)", line):
                in_interfaces = False

with zipfile.ZipFile(android_jar) as z:
    for n in z.namelist():
        if n.endswith(".class"):
            defined.add("L" + n[:-6] + ";")

missing = []
for child, ps in parents.items():
    for p in ps:
        if p not in defined and not p.startswith("Ljava/") and not p.startswith("Ljavax/"):
            missing.append((child, p))
        elif p.startswith("Ljavax/") and p not in defined:
            missing.append((child, p))

print("classes defined in the dex: %d" % len(parents))
if missing:
    print("MISSING PARENTS: %d" % len(missing))
    for child, p in sorted(set(missing)):
        print("  %s needs %s" % (child, p))
    sys.exit(1)
print("every class in the dex has its parent present")
