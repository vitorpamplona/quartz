#!/usr/bin/env python3
"""Lists references that cross the planned module graph the wrong way.

For every main-code file, module_of() (modules.py) names the module it belongs to. A reference
to a symbol whose file belongs to a module outside that module's dependency closure is a
violation: the file can't live there until the reference is cut or the target moves down.
Usage: tools/modules/check.py [-v] [--from MODULE]
"""
import os, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import symidx
from modules import module_of, closure

files = symidx.OUT
verbose = '-v' in sys.argv
only = sys.argv[sys.argv.index('--from') + 1] if '--from' in sys.argv else None
lines = collections.Counter()
bad = collections.defaultdict(set)
for rel, f in files.items():
    if 'Test' in f['ss']:
        continue
    m = module_of(rel)
    lines[m] += f['lines']
    cl = closure(m)
    for r in f['refs']:
        if 'Test' in files[r]['ss']:
            continue
        t = module_of(r)
        if t not in cl and (only is None or m == only):
            bad[(m, t, rel.split('/vitorpamplona/quartz/', 1)[1])].add(r.split('/vitorpamplona/quartz/', 1)[1])
for m, n in lines.most_common():
    print(f"{m:14}{n:8} lines")
print()
for (m, t, k), v in sorted(bad.items()):
    print(f"{m} -> {t}: {k}" + (("\n    " + "\n    ".join(sorted(v))) if verbose else f"  ({len(v)})"))
print(f"\n{len(bad)} files with violations")
sys.exit(1 if bad else 0)
