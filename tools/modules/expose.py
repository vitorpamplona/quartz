#!/usr/bin/env python3
"""Turns the `internal` declarations another module reaches into `@InternalQuartzApi` ones.

Reads Kotlin compiler output (a Gradle log) for "Cannot access '<decl>': it is internal" and, for
each declaration, finds the `internal` declarations of that kind and name in the modules' main
sources and rewrites `internal X` to `@InternalQuartzApi X` (public, opt-in, left out of the ABI
dumps). An expect and its actuals change together. A name declared `internal` in more than one
place is rewritten everywhere it is, so read the diff.

Usage: tools/modules/expose.py <gradle-log> [--dry-run]
"""
import collections
import glob
import os
import re
import sys

REPO = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
log = open(sys.argv[1]).read()
dry = '--dry-run' in sys.argv

wanted = collections.defaultdict(set)  # name -> kinds
for decl in set(re.findall(r"Cannot access '([^']*)': it is internal", log)):
    m = re.match(r'^(?:(?:\w+) )*?(fun|val|var|class|object|interface|typealias|constructor)\b\s*(?:<[^>]*>\s*)?(?:[\w<>?, ]+\.)?(\w+)?', decl)
    if not m:
        print('?', decl)
        continue
    kind, name = m.group(1), m.group(2)
    if kind == 'constructor':
        print('constructor (by hand):', decl)
        continue
    wanted[name].add(kind)

LINE = re.compile(r'^(\s*)internal ((?:(?:expect|actual|inline|suspend|data|abstract|open|sealed|enum|value|operator|infix|tailrec|override|const|lateinit) )*)(fun|val|var|class|object|interface|typealias)\b(\s*(?:<[^>]*>\s*)?(?:[\w<>?, ]+\.)?`?(\w+))')
IMPORT = 'import com.vitorpamplona.quartz.utils.InternalQuartzApi'
changed = 0
for path in glob.glob(os.path.join(REPO, 'quartz', '*', 'src', '*', 'kotlin', '**', '*.kt'), recursive=True):
    if 'Test' in path.split('/src/')[1].split('/')[0]:
        continue
    src = open(path).read()
    out = []
    hit = False
    for line in src.split('\n'):
        m = LINE.match(line)
        if m and m.group(5) in wanted:
            indent = m.group(1)
            out.append(f'{indent}@InternalQuartzApi')
            out.append(f'{indent}{m.group(2)}{m.group(3)}{line[m.end(3):]}')
            hit = True
            print(os.path.relpath(path, REPO), '|', line.strip()[:110])
        else:
            out.append(line)
    if not hit:
        continue
    changed += 1
    text = '\n'.join(out)
    pkg = re.search(r'^package (\S+)', text, re.M).group(1)
    if pkg != 'com.vitorpamplona.quartz.utils' and IMPORT not in text:
        imports = list(re.finditer(r'^import .*$', text, re.M))
        if imports:
            pos = imports[-1].end()
            text = text[:pos] + '\n' + IMPORT + text[pos:]
        else:
            p = re.search(r'^package .*$', text, re.M).end()
            text = text[:p] + '\n\n' + IMPORT + text[p:]
    if not dry:
        open(path, 'w').write(text)
print(f'{changed} files')
