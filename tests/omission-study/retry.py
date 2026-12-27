import json,sys
from pathlib import Path
root=Path(sys.argv[1])
ids=json.loads(Path('qa/omission-retry.json').read_text())['ids']
assert len(set(ids))==len(ids)>0
rows=[]
for line in (root/'cases.tsv').read_text().splitlines():
 fields=line.split('\t')
 if int(fields[0]) in ids:
  fields[1]='retry'
  rows.append('\t'.join(fields))
assert len(rows)==len(ids)
(root/'cases.tsv').write_text('\n'.join(rows)+'\n')
java=root/'Measure.java'
text=java.read_text()
assert text.count('if(cases.length()!=30)')==1
java.write_text(text.replace('if(cases.length()!=30)','if(cases.length()!='+str(len(ids))+')'))
shell=root/'measure.sh';shell.write_text(shell.read_text().replace('$SHARD 30','$SHARD '+str(len(ids))))
