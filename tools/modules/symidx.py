#!/usr/bin/env python3
"""Symbol index of every Kotlin file under quartz/src and quartz/<module>/src: top-level names per file, and the files each file references (imports, plus same-package names). Used by check.py."""
# symbol index: (pkg, name) -> files ; per file: referenced (pkg,name) via imports + same-package word refs
import os,re,json,collections
import sys, glob; REPO=os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','..')); P='com.vitorpamplona.quartz.'
decl_re=re.compile(r'^(?:@\S+\s+)*(?:(?:public|internal|private|protected|expect|actual|data|sealed|abstract|open|enum|value|inline|annotation|fun|const|operator|infix|tailrec|suspend|override|external)\s+)*(?:class|object|interface|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[\w<>?,. ]+\.)?`?(\w+)`?',re.M)
files={}
for root in sorted(glob.glob(os.path.join(REPO,'quartz','src'))+glob.glob(os.path.join(REPO,'quartz','*','src'))):
  for dp,_,fs in os.walk(root):
    for f in fs:
        if not f.endswith('.kt'): continue
        p=os.path.join(dp,f); src=open(p).read()
        m=re.search(r'^package\s+(\S+)',src,re.M)
        if not m or not (m.group(1)+'.').startswith(P): continue
        pkg=m.group(1)[len(P):]  # '' for the root package
        rel=os.path.relpath(p,REPO)
        # only top-level decls: lines starting at col 0
        names=set()
        for line in src.split('\n'):
            if line[:1].isspace() or not line: continue
            mm=decl_re.match(line)
            if mm and not line.startswith('private '): names.add(mm.group(1))
        files[rel]={'pkg':pkg,'ss':rel.split('/src/',1)[1].split('/')[0],'names':sorted(names),'lines':src.count('\n')}
idx=collections.defaultdict(list)
for rel,f in files.items():
    for n in f['names']: idx[(f['pkg']+'.' if f['pkg'] else '')+n].append(rel)
known=set(f['pkg'] for f in files.values())
bypkg=collections.defaultdict(list)
for rel,f in files.items(): bypkg[f['pkg']].append(rel)
for rel,f in files.items():
    src=open(os.path.join(REPO,rel)).read()
    refs=set()
    for im in re.findall(r'^import\s+'+re.escape(P)+r'([\w.]+)',src,re.M):
        if im in idx: refs.update(idx[im])
        else:
            # package import or nested; take longest known package prefix -> all files in it (coarse)
            parts=im.split('.')
            for i in range(len(parts)-1,0,-1):
                q='.'.join(parts[:i+1])
                if q in idx: refs.update(idx[q]); break
            else:
                pk='.'.join(parts[:-1]) if '.'.join(parts[:-1]) in known else im
                if im.endswith('*') or pk==im: refs.update(bypkg.get(pk.rstrip('.*'),[]))
    # Comments, and string literals with no template in them, aren't references: a class name
    # in a plain string is a lookup by name at run time (core's list of the modules' KindModules).
    code=re.sub(r'//[^\n]*|/\*.*?\*/','',src,flags=re.S)
    code=re.sub(r'"(?:[^"\\$\n]|\\.)*"','""',code)
    words=set(re.findall(r'\b([A-Za-z_]\w*)\b',code))
    # A name this file declares itself is its own overload (`summary()`, `geohashes()` on
    # another receiver), not a reference to the same name elsewhere in the package.
    words-=set(f['names'])
    for other in bypkg[f['pkg']]:
        if other==rel: continue
        if words & set(files[other]['names']): refs.add(other)
    refs.discard(rel)
    f['refs']=sorted(refs)
OUT=files

