# Regenerates references/nip-catalog.md from the quartz source tree.
import glob, os, re, sys
HEADER = """# Quartz package catalog

Every top-level package under `com/vitorpamplona/quartz/` in the modules'
`quartz/<module>/src/commonMain/kotlin/`, and the event classes it defines, keyed by their
`const val KIND`. Generated from the tree by `scripts/nip-catalog.py`; regenerate it after adding a package or a kind
instead of editing by hand:

```bash
python3 .claude/skills/nostr-expert/scripts/nip-catalog.py \\
  > .claude/skills/nostr-expert/references/nip-catalog.md
```

"No event kinds" means the package holds tags, crypto, codecs or client helpers only.
The same kind under two classes is real (tag-dispatched kinds such as 30301/38000) —
grep the class. `ls` of the package root stays the ground truth, and
`scripts/nip-lookup.sh <NN>` lists one package's files.
"""
# One package can span modules (`nip01Core/` is in core, client, store and server), so a
# package's row reads its directory in every module.
roots = sys.argv[1:] or sorted(glob.glob('quartz/*/src/commonMain/kotlin/com/vitorpamplona/quartz'))
kre = re.compile(r'const val KIND\s*=\s*([0-9_]+)')
def scan(rel):
    out = []
    for dp, dn, fn in (w for root in roots for w in os.walk(os.path.join(root, rel))):
        for f in sorted(fn):
            if not f.endswith('.kt'): continue
            t = open(os.path.join(dp, f), encoding='utf-8').read()
            for m in kre.finditer(t):
                out.append((int(m.group(1).replace('_','')), f[:-3]))
    return sorted(set(out))
def row(name):
    ev = scan(name)
    cells = ', '.join(f'{c} {k}' for k, c in ev) if ev else '(no event kinds: tags/utilities)'
    return f'| `{name}/` | {cells} |'
def subdirs(rel):
    return sorted({d for root in roots if os.path.isdir(os.path.join(root, rel))
                   for d in os.listdir(os.path.join(root, rel)) if os.path.isdir(os.path.join(root, rel, d))})
dirs = subdirs('')
print(HEADER)
print('## Standard NIP packages (`nipXX*`)\n')
print('| Package | Event classes (kind) |\n|---|---|')
for d in dirs:
    if d.startswith('nip'): print(row(d))
print('\n## Non-NIP protocol families\n')
print('| Package | Event classes (kind) |\n|---|---|')
for d in dirs:
    if not d.startswith('nip') and d not in ('experimental','utils'):
        print(row(d))
print('\n## `experimental/` (draft / unmerged NIPs)\n')
print('| Package | Event classes (kind) |\n|---|---|')
for d in subdirs('experimental'):
    print(row('experimental/'+d))
