"""Freeze a keyboard-independent Android Space sample using UD English GUM r2.17."""
import hashlib,random,re,sys
from pathlib import Path
source=Path(sys.argv[1]).read_bytes()
assert hashlib.sha256(source).hexdigest()=='b878a09cd66bac2a714cd15bc3d5eb81bfcb6f2f35c414168b161b029d31435b'
old={'house','nuclear','scene','never','sooooo','midnight','mouths','relationship','advice','think','precious','combo','years','listed','girls','effort','certain','gross','wrote','prettty','cheerleading','meeting','mopping','google','memphis'}
data=[]
for sent in source.decode().split('\n\n'):
 if not sent.strip():continue
 sentid=next((l.removeprefix('# sent_id = ') for l in sent.splitlines() if l.startswith('# sent_id = ')),'')
 words=[l.split('\t') for l in sent.splitlines() if re.match(r'^\d+\t',l)]
 for ix in range(2,len(words)):
  a,b,w=(r[1] for r in words[ix-2:ix+1])
  if not re.fullmatch('[A-Za-z]+',a) or not re.fullmatch('[A-Za-z]+',b):continue
  if not re.fullmatch('[a-z]{4,11}',w) or w in old:continue
  if words[ix][3] not in {'NOUN','VERB','ADJ','ADV','AUX','ADP'}:continue
  data.append((sentid,ix,a,b,w))
rnd=random.Random(2904737)
rnd.shuffle(data)
xy={c:(n+offset,row) for row,(s,offset) in enumerate([('qwertyuiop',0),('asdfghjkl',.25),('zxcvbnm',.75)]) for n,c in enumerate(s)}
def mutate(w,op):
 if op=='transpose':
  i=rnd.choice([j for j in range(len(w)-1) if w[j]!=w[j+1]])
  return w[:i]+w[i+1]+w[i]+w[i+2:]
 i=rnd.randrange(len(w));c=w[i]
 if op=='omit':return w[:i]+w[i+1:]
 if op=='double':return w[:i]+c+w[i:]
 x,y=xy[c]
 near=[k for k,(a,b) in xy.items() if k!=c and (a-x)**2+(b-y)**2<=1.55**2]
 return w[:i]+rnd.choice(near)+w[i+1:]
ops=['transpose','omit','double','adjacent']*30+['literal']*60
rnd.shuffle(ops)
seen=set(old);seen_sent=set();out=[]
for op in ops:
 while data:
  sid,i,a,b,w=data.pop()
  if sid not in seen_sent and w not in seen and len(set(w))>1:break
 else:raise ValueError('not enough unique prompts')
 seen.add(w);seen_sent.add(sid)
 q=w if op=='literal' else mutate(w,op)
 k=len(out);out.append('\t'.join([str(k+1),str(k%6),op,a,b,q,w,sid,str(i)]))
Path(sys.argv[2]).write_text('\n'.join(out)+'\n')
