from pathlib import Path
import shutil,sys
root=Path(__file__).resolve().parents[2]
dest=Path(sys.argv[1])
shutil.copytree(root/'tests/space-study',dest)
fresh=(root/'tests/omission-study/cases.tsv').read_text()
old=[l.split('\t') for l in (root/'tests/space-study/cases.tsv').read_text().splitlines() if l.split('\t')[2]=='omit']
assert len(old)==30 and len(fresh.splitlines())==180
for i,r in enumerate(old,181):
    r[:3]=[str(i),'original','replay']
(dest/'cases.tsv').write_text(fresh+''.join('\t'.join(r)+'\n' for r in old))
