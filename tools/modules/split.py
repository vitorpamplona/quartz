#!/usr/bin/env python3
"""Moves quartz/src's main sources into the module projects (quartz/<module>/src/...) by
modules.py's RULES, with `git mv` so history follows. Tests stay in quartz/src (the umbrella).
Usage: tools/modules/split.py [--dry-run]"""
import os, sys, subprocess, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from modules import module_of, DEPS
REPO = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
SRC = os.path.join(REPO, 'quartz', 'src')
dry = '--dry-run' in sys.argv
moves = collections.defaultdict(list)
for top in sorted(os.listdir(SRC)):
    if 'Test' in top or top == 'nativeInterop':
        continue
    for dp, _, fs in os.walk(os.path.join(SRC, top)):
        for f in fs:
            p = os.path.join(dp, f)
            rel = os.path.relpath(p, SRC)
            if '/kotlin/com/vitorpamplona/quartz/' not in rel and not f.endswith('.kt'):
                continue
            moves[module_of(rel) if '/kotlin/com/vitorpamplona/quartz/' in rel else 'nips'].append(rel)
for m, files in sorted(moves.items()):
    print(m, len(files))
    if dry:
        continue
    for rel in files:
        dst = os.path.join(REPO, 'quartz', m, 'src', rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        subprocess.run(['git', 'mv', os.path.join(SRC, rel), dst], check=True, cwd=REPO)
