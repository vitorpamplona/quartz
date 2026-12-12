"""Rewrites `quartz/src/<mainSourceSet>/kotlin/<path>` citations to the module that now holds them.

A path whose file or directory lives in one module becomes `quartz/<module>/src/...`. A
directory split over several modules is listed, not rewritten: cite one module's part by hand.
Test source sets stay in the umbrella (`quartz/src/<x>Test/`) and are left alone.

Usage: tools/modules/repath.py <file>... [--dry-run]
"""
import os
import re
import sys

REPO = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
MODULES = sorted(d for d in os.listdir(os.path.join(REPO, 'quartz'))
                 if os.path.isfile(os.path.join(REPO, 'quartz', d, 'build.gradle.kts')))
PATH = re.compile(r'quartz/src/(\w+?Main|jvmAndroid)/kotlin/([\w/.\-]*)')
dry = '--dry-run' in sys.argv


def owners(ss, rel):
    rel = rel.rstrip('/.')
    return [m for m in MODULES if os.path.exists(os.path.join(REPO, 'quartz', m, 'src', ss, 'kotlin', rel))]


for path in (a for a in sys.argv[1:] if not a.startswith('--')):
    text = open(path).read()

    def sub(match):
        ss, rel = match.group(1), match.group(2)
        found = owners(ss, rel)
        if len(found) == 1:
            return f'quartz/{found[0]}/src/{ss}/kotlin/{rel}'
        print(f'{path}: {match.group(0)} -> {found or "nowhere"}', file=sys.stderr)
        return match.group(0)

    new = PATH.sub(sub, text)
    if new != text:
        print(f'rewrote {path}')
        if not dry:
            open(path, 'w').write(new)
