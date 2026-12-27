"""Build a temporary copy of the editor probe to measure rapid final-letter-to-Space touches."""
from pathlib import Path
import shutil,sys,os
root=Path(__file__).resolve().parents[2]; dst=Path(sys.argv[1]);mode=sys.argv[2]
shutil.copytree(root/'tests/space-study',dst)
if mode=="makeup":
    ids={int(n) for n in os.environ["ITEMS"].split(",")}
    rows=[]
    for line in (dst/"cases.tsv").read_text().splitlines():
        f=line.split("\t")
        if int(f[0]) in ids:
            f[1]="makeup";rows.append("\t".join(f))
    assert len(ids)==len(rows)
    (dst/"cases.tsv").write_text("\n".join(rows)+"\n")
else:
    shutil.copy2(root/'tests/space-timing/diagnostics.tsv',dst/'cases.tsv')
count=str(len(rows)) if mode=="makeup" else ("18" if mode.startswith("fast") else "25")
p=dst/'Measure.java'
s=p.read_text().replace('if(cases.length()!=30)', 'if(cases.length()!='+count+')')
s=s.replace('if(!group.equals(f[1]))continue;','if(!'+('"makeup"' if mode=='makeup' else ('"fast"' if mode.startswith('fast') else '"original"'))+'.equals(f[1]))continue;')
if mode.endswith('immediate'):
 a=s.index('        for(char c:query.toCharArray())')
 b=s.index('        long until=',a)
 s=s[:a]+'''        for(int i=0;i<query.length();i++){
            Rect key=keys.get(String.valueOf(query.charAt(i)));
            if(key==null)return r.put("error","letter missing");
            if(i==query.length()-1)runOnMainSync(()->editor.arm());
            tap(key);
            if(i<query.length()-1)SystemClock.sleep(80);
        }
        long letterUp=lastUp;
        Rect space=keys.get("space");
        boolean delivered=tap(space);
        r.put("injected",delivered).put("spaceTouch",space.flattenToString())
            .put("letterUpToSpaceDownMs",lastDown-letterUp);
'''+s[b:]
 s=s.replace('        boolean ack=observed[0].endsWith(" ")&&events.length()>0;', '''        boolean typed=false;
        for(int n=0;n<events.length();n++){
            JSONObject e=events.getJSONObject(n);
            typed |= (prefix+query).equalsIgnoreCase(e.optString("text"));
        }
        r.put("typedStimulusObserved",typed);
        boolean ack=typed&&observed[0].endsWith(" ")&&events.length()>0;''')
 s=s.replace('    private boolean tap(Rect r){','    private long lastDown,lastUp;\n    private boolean tap(Rect r){').replace('MotionEvent ev=MotionEvent.obtain(t,SystemClock.uptimeMillis(),a,r.centerX(),r.centerY(),0);','long et=SystemClock.uptimeMillis();\n            if(a==MotionEvent.ACTION_DOWN)lastDown=et;else lastUp=et;\n            MotionEvent ev=MotionEvent.obtain(t,et,a,r.centerX(),r.centerY(),0);')
p.write_text(s)
p=dst/'measure.sh';p.write_text(p.read_text().replace('$SHARD 30','$SHARD '+count))
