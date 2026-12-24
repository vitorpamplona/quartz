#!/usr/bin/env python3
"""Checks that splitting Quartz into modules removed nothing from its public API.

Compares the ABI at a git ref (the single dump, quartz/api/, before the split; the union of the
module dumps, quartz/*/api/, after it) with the union of every module's dump in the working tree,
so it also holds when a file or a whole module moves into another. Each class in the old JVM and
Android dumps must still exist, in exactly one module, with every member it had; each declaration
line of the old klib dumps must appear in some module's klib dump. A class may gain members and supertypes
(a minor release); a missing class or member is a break for compiled dependents. An abstract member
may get a body (`abstract` becomes `open`): JLS 13.4.16, compiled subclasses that override it
still link. A final klib member may turn open (a draft class a graduated one extends): its callers
link the same way.

Usage: tools/modules/abi-union-check.py [<git-ref>]   (default: origin/main, the last release's tree)
"""
import glob
import os
import re
import subprocess
import sys

REPO = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
REF = sys.argv[1] if len(sys.argv) > 1 else 'origin/main'


def old(path):
    return subprocess.run(['git', 'show', f'{REF}:{path}'], cwd=REPO, check=True, capture_output=True, text=True).stdout


def old_dumps(pattern):
    """The text of every dump at REF whose path matches pattern (quartz/api/ or quartz/*/api/)."""
    paths = subprocess.run(['git', 'ls-tree', '-r', '--name-only', REF, 'quartz'], cwd=REPO, check=True, capture_output=True, text=True).stdout.split()
    return [old(p) for p in paths if re.fullmatch(pattern, p)]


def classes(text):
    """class name -> (supertypes, member lines) from a JVM .api dump."""
    out = {}
    for block in re.split(r'\n\n+', text.strip()):
        lines = block.strip().split('\n')
        m = re.match(r'^(.*?)(?:class|interface) (\S+)(?: : (.*?))? \{$', lines[0])
        if not m:
            continue
        supers = set(s.strip() for s in (m.group(3) or '').split(',') if s.strip())
        out[m.group(2)] = (supers, set(l.strip() for l in lines[1:-1]))
    return out


def check_jvm(kind):
    before = {}
    for text in old_dumps(rf'quartz/(?:[a-z]+/)?api/{kind}/[a-z]+\.api'):
        before.update(classes(text))
    after = {}
    owner = {}
    for path in sorted(glob.glob(os.path.join(REPO, 'quartz', '*', 'api', kind, '*.api'))):
        module = path.split(os.sep)[-4]
        for name, value in classes(open(path).read()).items():
            if name in after:
                print(f'{kind}: {name} is in both {owner[name]} and {module}')
                return 1
            after[name] = value
            owner[name] = module
    problems = 0
    for name, (supers, members) in before.items():
        if name not in after:
            print(f'{kind}: class {name} is gone')
            problems += 1
            continue
        new_supers, new_members = after[name]
        for s in sorted(supers - new_supers):
            # A supertype may be replaced by a subtype of it (WebSocketListener by
            # UnguardedWebSocketListener): the old one still holds through the new.
            if not any(s in after.get(n, (set(), set()))[0] for n in new_supers):
                print(f'{kind}: {name} lost supertype {s}')
                problems += 1
        for member in sorted(members - new_members):
            if ' abstract ' in member and member.replace(' abstract ', ' ', 1) in new_members:
                continue  # abstract -> open: binary compatible
            print(f'{kind}: {name} lost {member}')
            problems += 1
    print(f'{kind}: {len(before)} classes before, {len(after)} after, in {len(set(owner.values()))} modules; {problems} problems')
    return problems


def check_klib():
    def decls(text):
        return set(
            l.strip() for l in text.split('\n')
            if l.strip() and not l.startswith('//') and not l.strip().startswith('// ') and l.strip() not in ('}', '{')
        )
    before = set()
    for text in old_dumps(r'quartz/(?:[a-z]+/)?api/[a-z]+\.klib\.api'):
        before |= decls(text)
    after = set()
    for path in glob.glob(os.path.join(REPO, 'quartz', '*', 'api', '*.klib.api')):
        after |= decls(open(path).read())
    # A class header line changes when the class gains a supertype; judge those by the JVM dumps.
    # abstract -> open (an abstract member that got a body) is binary compatible, and so is
    # final -> open (a member of a draft class a graduated one extends).
    missing = sorted(
        l for l in before - after
        if not re.match(r'^(?:\w+ )*(?:class|interface|object) ', l)
        and re.sub(r'^(?:abstract|final) ', 'open ', l) not in after
    )
    for l in missing[:50]:
        print(f'klib: lost {l}')
    print(f'klib: {len(before)} declarations before, {len(after)} after; {len(missing)} missing')
    return len(missing)


sys.exit(1 if check_jvm('jvm') + check_jvm('android') + check_klib() else 0)
