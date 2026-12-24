#!/usr/bin/env python3
"""Maps every test file to the module whose tests it belongs with.

A test's home is the module of its package (modules.py RULES), the code it tests, when that
module can reach every main file the test does (directly, and through the test files it uses:
helpers, fixtures, expect/actual pairs) through its own dependencies or test dependencies that
make no cycle. Core takes no test dependencies: its tests run alone. A test its package's module
can't host goes to the lowest module that can. The tests `PINNED` names (they need every module
installed: the registry sweeps, the goldens, the docs' samples) stay in the umbrella.

A test file used by tests of more than one home is a shared fixture: it can't be in one module's
test source set, which no other module sees, so it goes to `quartz/testing` (main code, not
published), whose dependencies must then cover its needs.

Usage: tools/modules/test_homes.py [--files] [--moves]
  (default) a summary per home and the shared fixtures
  --files   every test file and its home
  --moves   `src dst` lines for the files that are not in their home yet
"""
import os, re, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import symidx
from modules import DEPS, FIXTURES, module_of, closure, rule_of

REPO = symidx.REPO
UMBRELLA = 'umbrella'

# Tests that need every module installed, whatever they import: they sweep the kind space or
# compare against a golden of all of it, or compile the docs against the whole API. Prefixes under
# com/vitorpamplona/quartz/, matched on the path inside the source set.
PINNED = [
    'docs/',
    'kinds/KindRegistryTest.kt', 'kinds/KindRegistryGoldenTest.kt', 'kinds/KindNamesCoverageTest.kt',
    'kinds/ContentFormatsTest.kt', 'kinds/KindDispatchBenchmark.kt', 'kinds/FirstParseBenchmark.kt',
    'kinds/KindModuleServicesTest.kt',  # the JVM's module names against every module's services file
    'nip50Search/SearchableKindsTest.kt', 'nip50Search/IndexableContentGoldenTest.kt',
    'utils/EventFactoryJitSizeTest.kt',
    'kinds/LoadEveryKindModule.',  # the web's sweeps load every module first (KindRegistry's KDoc)
    # Core's mechanisms checked against the kinds of several modules, through the registry.
    'utils/UnrecognizedShapeTest.kt',  # the shared kinds of nips and the protocol modules
    'nip50Search/EventSearchMatcherTest.kt',  # NIP-50 matching on the catalogue's and the protocols' kinds
    'nip01Core/hints/SubjectReferencesTest.kt',  # every module's SubjectReferences contributions
    # Pinned against Jackson with every kind typed: the outcomes name each event's class.
    'nip01Core/kite/KiteReaderPinnedTest.kt', 'nip01Core/kite/KiteReaderFramePinnedTest.kt',
]

# Tests that reach other modules' kinds only at run time, through the kind registry (an Event of
# kind 1 that EventFactory types, a SubjectReferences lookup), so no import shows it. A test of
# core's code that needs nips' kinds installed is nips'. A missing entry shows up as a core test
# that fails alone (`:quartz:core:jvmTest`) and passed in the umbrella.
RUNTIME_NEEDS = {
    'nip50Search/IndexableFieldVisitorTest.kt': {'nips'},
}

files = symidx.OUT


def where(rel):
    """The module a file is in now: a module name, or UMBRELLA for quartz/src."""
    parts = rel.split('/')
    return parts[1] if parts[2] == 'src' else UMBRELLA


def is_test(rel):
    """A test file, or a fixture: quartz/testing's main code is test code."""
    return 'Test' in files[rel]['ss'] or where(rel) == FIXTURES


def inner(rel):
    return re.split(r'/(?:kotlin|java)/com/vitorpamplona/quartz/', rel, maxsplit=1)[1]


tests = sorted(r for r in files if is_test(r))
# The iOS test cinterop (appleTestFixtures: Network and Security headers) stays the umbrella's:
# in a module with main code it would stop that module's iOS klibs from cross-compiling on Linux.
APPLE_TEST_FIXTURES = 'com.vitorpamplona.quartz.testfixtures'
pinned = {t for t in tests if any(inner(t).startswith(p) for p in PINNED) or APPLE_TEST_FIXTURES in open(os.path.join(REPO, t)).read()}

# need(t): the modules of the main files t reaches, through test files too. A fixpoint, since test
# files reference each other in cycles (expect/actual, helpers that call back).
need = {t: {module_of(r) for r in files[t]['refs'] if not is_test(r)} | RUNTIME_NEEDS.get(inner(t), set()) for t in tests}
changed = True
while changed:
    changed = False
    for t in tests:
        for r in files[t]['refs']:
            if is_test(r) and not need[r] <= need[t]:
                need[t] |= need[r]
                changed = True


def lowest(mods):
    """The module whose closure covers mods with the fewest modules, or None when none, or several
    incomparable ones, do."""
    cands = [m for m in DEPS if mods <= closure(m)]
    if not cands:
        return None
    best = min(len(closure(m)) for m in cands)
    top = [m for m in cands if len(closure(m)) == best]
    return top[0] if len(top) == 1 else None


# Core's tests run with no other module installed (CoreAloneTest), so they take no test
# dependencies; any other module's tests may depend on modules that don't depend on it.
ALONE = {'core'}
TEST_DEP_ORDER = ['client', 'relay', 'store', 'store-sqlite', 'nips']  # who hosts a mixed test whose package can't


def can_host(m, mods):
    """m's tests can reach mods: through m's own dependencies, or test dependencies on modules that
    don't depend on m (no cycle)."""
    extra = mods - closure(m)
    if not extra:
        return True
    return m not in ALONE and all(m not in closure(d) for d in extra)


def subject(t):
    """The path of the code t tests: FooTest.kt tests Foo.kt, so a rule naming Foo.kt places it."""
    path = inner(t)
    for suffix in ('Test.kt', 'Tests.kt', 'Benchmark.kt'):
        if path.endswith(suffix):
            return path[: -len(suffix)] + '.kt'
    return path


home = {}
for t in tests:
    pkg = rule_of(subject(t))
    if t in pinned:
        home[t] = UMBRELLA
    elif can_host(pkg, need[t]):
        home[t] = pkg  # with the code it tests
    else:
        # The lowest module that covers what the test needs, if it is one of those modules; a
        # module above them all (buzz, for a client-and-relay test) only covers it by accident, so
        # the infrastructure modules, with test dependencies, come first.
        low = lowest(need[t])
        by_order = next((m for m in TEST_DEP_ORDER if m in need[t] and can_host(m, need[t])), None)
        home[t] = (low if low in need[t] else None) or by_order or low or UMBRELLA

# A test that uses a pinned file is pinned too.
changed = True
while changed:
    changed = False
    for t in tests:
        if home[t] != UMBRELLA and any(is_test(r) and home[r] == UMBRELLA and r in pinned for r in files[t]['refs']):
            home[t] = UMBRELLA
            changed = True

# A helper (a test file other tests use) goes with its users when they all have one home that can
# host it: AppleTestIdentity is namecoin's, whatever its package says.
users = collections.defaultdict(set)
for t in tests:
    for r in files[t]['refs']:
        if is_test(r):
            users[r].add(t)
changed = True
while changed:
    changed = False
    for r in tests:
        homes = {home[u] for u in users[r] if u != r}
        if r not in pinned and len(homes) == 1:
            (h,) = homes
            if h != home[r] and (h == UMBRELLA or can_host(h, need[r])):
                home[r] = h
                changed = True

# Shared fixtures: test files whose users have other homes than theirs.
shared = set()
changed = True
while changed:
    changed = False
    for r in tests:
        if r in shared or home[r] == UMBRELLA:
            continue
        if any(home[u] != home[r] and u not in shared for u in users[r]) or any(u in shared for u in users[r] if home[u] != home[r]):
            shared.add(r)
            changed = True
# A fixture's own test helpers must be fixtures as well.
changed = True
while changed:
    changed = False
    for s in list(shared):
        for r in files[s]['refs']:
            if is_test(r) and r not in shared and home[r] != UMBRELLA:
                shared.add(r)
                changed = True
for s in shared:
    home[s] = FIXTURES


def dest(t):
    h = home[t]
    if h == FIXTURES and where(t) == FIXTURES:
        return t
    ss_and_rest = t.split('/src/', 1)[1]
    if where(t) == FIXTURES:
        # A fixture only one module's tests still use goes back to that module's tests.
        ss, rest = ss_and_rest.split('/', 1)
        ss_and_rest = {'commonMain': 'commonTest', 'jvmAndroid': 'jvmAndroidTest', 'nonWebMain': 'nonWebTest',
                       'jvmMain': 'jvmTest', 'nativeMain': 'nativeTest', 'appleMain': 'appleTest', 'iosMain': 'iosTest',
                       'linuxMain': 'linuxTest', 'jsMain': 'jsTest', 'wasmJsMain': 'wasmJsTest', 'webMain': 'webTest',
                       'nonJvmMain': 'nonJvmTest', 'androidMain': 'androidHostTest'}[ss] + '/' + rest
    if h == UMBRELLA:
        return 'quartz/src/' + ss_and_rest
    if h == FIXTURES:
        ss, rest = ss_and_rest.split('/', 1)
        main_ss = {'commonTest': 'commonMain', 'jvmAndroidTest': 'jvmAndroid', 'nonWebTest': 'nonWebMain',
                   'jvmTest': 'jvmMain', 'nativeTest': 'nativeMain', 'appleTest': 'appleMain', 'iosTest': 'iosMain',
                   'linuxTest': 'linuxMain', 'jsTest': 'jsMain', 'wasmJsTest': 'wasmJsMain', 'webTest': 'webMain',
                   'nonJvmTest': 'nonJvmMain', 'androidHostTest': 'androidMain'}.get(ss)
        if main_ss is None:
            raise SystemExit(f'fixture {t} is in {ss}, which the fixtures module has no main source set for')
        return f'quartz/{FIXTURES}/src/{main_ss}/{rest}'
    return f'quartz/{h}/src/' + ss_and_rest


if __name__ == '__main__':
    if '--files' in sys.argv:
        for t in tests:
            print(f'{home[t]:14} {t}')
    elif '--moves' in sys.argv:
        for t in tests:
            d = dest(t)
            if d != t:
                print(t, d)
    else:
        count = collections.Counter(home[t] for t in tests)
        for h, n in count.most_common():
            print(f'{h:14}{n:6}')
        fixture_needs = set().union(*(need[s] for s in shared)) if shared else set()
        print(f'\n{len(shared)} shared fixtures, needing {sorted(fixture_needs)}:')
        for s in sorted(shared):
            print(f'   {sorted(need[s])}  {s}')
        deps = collections.defaultdict(set)
        for t in tests:
            if home[t] not in (UMBRELLA, FIXTURES):
                deps[home[t]] |= need[t] - closure(home[t])
                if any(is_test(r) and home[r] == FIXTURES for r in files[t]['refs']):
                    deps[home[t]].add(FIXTURES)
        print('\ntest dependencies:')
        for m in sorted(deps):
            if deps[m]:
                print(f'   {m:14} {sorted(deps[m])}')
        stuck = [t for t in tests if home[t] == UMBRELLA and t not in pinned]
        print(f'\n{len(stuck)} tests no single module covers:')
        for t in stuck:
            print(f'   {sorted(need[t])}  {t}')
