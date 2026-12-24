#!/usr/bin/env python3
"""Lists references that cross the planned module graph the wrong way.

For every main-code file, module_of() (modules.py) names the module it belongs to. A reference
to a symbol whose file belongs to a module outside that module's dependency closure is a
violation: the file can't live there until the reference is cut or the target moves down.
It also fails when DEPS (modules.py) no longer matches the modules' build.gradle.kts files, the
graph Gradle compiles against, and when a module's name is a target's: the umbrella publishes
each target as quartz-<target> (quartz-jvm, quartz-android, ...), so a module named like one
would publish a second artifact at the same coordinates. And it fails when a test isn't in the
module tools/modules/test_homes.py names for it, or reaches past its module's closure and TEST_DEPS.
Usage: tools/modules/check.py [-v] [--from MODULE]
"""
import os, re, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import symidx
from modules import DEPS, FIXTURES, FIXTURE_DEPS, TEST_DEPS, module_of, closure, test_closure

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
# A module's project dependencies per kind of source set: `gradle` the main ones, `gradle_test` its
# tests' (a block whose source set ends in Test), in its build.gradle.kts.
header = re.compile(r'^        (?:getByName\("(\w+)"\)|(\w+))\s*\{', re.M)
gradle, gradle_test = {}, {}
for m in list(DEPS) + [FIXTURES]:
    with open(os.path.join(root, 'quartz', m, 'build.gradle.kts')) as f:
        text = f.read()
    gradle[m], gradle_test[m] = set(), set()
    heads = [(h.start(), h.group(1) or h.group(2)) for h in header.finditer(text)]
    for dep in re.finditer(r'project\(":quartz:([a-z-]+)"\)', text):
        ss = next((name for at, name in reversed(heads) if at < dep.start()), 'commonMain')
        (gradle_test if ss.endswith('Test') else gradle)[m].add(dep.group(1))
def gradle_closure(m, seen=None):
    seen = set() if seen is None else seen
    for d in gradle[m]:
        if d not in seen:
            seen.add(d)
            gradle_closure(d, seen)
    return seen
planned_deps = dict(DEPS, **{FIXTURES: FIXTURE_DEPS})
drift = {m: (set(planned_deps[m]), gradle_closure(m)) for m in planned_deps if set(planned_deps[m]) != gradle_closure(m)}
for m, (planned, built) in sorted(drift.items()):
    print(f"DEPS['{m}'] is {sorted(planned)}, its build.gradle.kts reaches {sorted(built)}")
test_drift = {m: (set(TEST_DEPS.get(m, [])), gradle_test[m]) for m in DEPS if set(TEST_DEPS.get(m, [])) != gradle_test[m]}
for m, (planned, built) in sorted(test_drift.items()):
    print(f"TEST_DEPS['{m}'] is {sorted(planned)}, its build.gradle.kts gives its tests {sorted(built)}")

# The targets of build-logic's quartz.kmp-module convention, as their publications' artifact suffixes.
TARGET_ARTIFACTS = {'jvm', 'android', 'iosarm64', 'iossimulatorarm64', 'macosarm64', 'linuxx64', 'js', 'wasm-js', 'metadata'}
clashes = sorted(m for m in DEPS if m in TARGET_ARTIFACTS)
for m in clashes:
    print(f"module '{m}' would publish quartz-{m}, the umbrella's {m} target artifact: rename it")

# Every main file sits in the module RULES names for its path: the rules are the map a reader (and
# this script, for the umbrella's files) goes by, so a file moved without its rule is a wrong map.
from modules import rule_of
misplaced = []
for m in DEPS:
    src = os.path.join(root, 'quartz', m, 'src')
    for dp, _, fs in os.walk(src):
        if 'Test' in os.path.relpath(dp, src).split(os.sep)[0]:
            continue
        for fn in fs:
            parts = os.path.join(dp, fn).split('/kotlin/com/vitorpamplona/quartz/', 1)
            if fn.endswith('.kt') and len(parts) == 2 and rule_of(parts[1]) != m:
                misplaced.append((m, rule_of(parts[1]), parts[1]))
for m, r, path in sorted(misplaced):
    print(f"{path} is in {m}, but RULES put it in {r}: move it or add a rule")

files = symidx.OUT
verbose = '-v' in sys.argv
only = sys.argv[sys.argv.index('--from') + 1] if '--from' in sys.argv else None
lines = collections.Counter()
bad = collections.defaultdict(set)
for rel, f in files.items():
    if 'Test' in f['ss']:
        continue
    m = module_of(rel)
    if m == FIXTURES:
        continue  # test code: checked with the tests below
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

# Tests: each one is in the module test_homes.py names for it, and reaches nothing beyond that
# module's closure and TEST_DEPS (through the fixtures too: a core test can't use the test relay).
import test_homes
stray, overreach = [], []
for t in test_homes.tests:
    at = test_homes.where(t)
    if at == FIXTURES and test_homes.home[t] == FIXTURES:
        continue
    if at != test_homes.home[t]:
        stray.append((t, at, test_homes.home[t]))
    elif at not in (test_homes.UMBRELLA, FIXTURES):
        extra = test_homes.need[t] - test_closure(at) - {FIXTURES}
        if extra:
            overreach.append((t, at, extra))
for t, at, h in sorted(stray):
    print(f"{t} is in {at}, but its home is {h} (tools/modules/test_homes.py --files): move it")
for t, at, extra in sorted(overreach):
    print(f"{t} reaches {sorted(extra)}, outside {at}'s closure and TEST_DEPS")
print(f"{len(test_homes.tests)} test files checked")
sys.exit(1 if bad or drift or test_drift or clashes or misplaced or stray or overreach else 0)
