"""Drive the packaged Android WebView with the visible text and real touch coordinates.

WebView may retain collapsed virtual accessibility descendants while the drawn
HTML disclosure is expanded. Use the compositor screenshot as the assertion.
"""
from pathlib import Path
import csv, io, os, re, subprocess, sys, time

mode, out = sys.argv[1], Path(sys.argv[2])
current = out / (mode + "-current.png")
def read():
    current.write_bytes(subprocess.check_output(["adb","exec-out","screencap","-p"],timeout=10))
    # Fixed Pixel 2 viewport. OCR only the upper 72% where all navigation
    # controls live, then map centers back to native screencap coordinates.
    raster=subprocess.check_output(["ffmpeg","-nostdin","-v","error","-threads","1","-i",str(current),
        "-vf","crop=iw:ih*0.72:0:0,scale=720:-2","-threads","1","-frames:v","1","-f","image2pipe","-vcodec","png","-"])
    result=subprocess.run(["tesseract","stdin","stdout","--psm","6","--dpi","160","tsv"],input=raster,
        capture_output=True,check=True,env={**os.environ,"OMP_THREAD_LIMIT":"1","OMP_NUM_THREADS":"1"})
    scale=int.from_bytes(current.read_bytes()[16:20],"big")/720.0
    rows=list(csv.DictReader(io.StringIO(result.stdout.decode()),delimiter="\t"))
    tokens=[]
    for r in rows:
        text=re.sub(r"[^a-z0-9]+","",r["text"].casefold())
        if text: tokens.append((text,tuple(round(int(r[k])*scale) for k in ("left","top","width","height"))))
    return tokens

def bounds(tokens,phrase):
    words=phrase.lower().split()
    for i in range(len(tokens)-len(words)+1):
        if [w for w,_ in tokens[i:i+len(words)]] != words: continue
        boxes=[b for _,b in tokens[i:i+len(words)]]
        l=min(e[0] for e in boxes);t=min(e[1] for e in boxes)
        r=max(e[0]+e[2] for e in boxes);b=max(e[1]+e[3] for e in boxes)
        return ((l+r)//2,(t+b)//2)

def wait_screen(label,*required):
    deadline=time.monotonic()+35
    while time.monotonic()<deadline:
        tokens=read()
        if all(bounds(tokens, phrase) is not None for phrase in required):
            (out/f"{mode}-{label}.png").write_bytes(current.read_bytes())
            (out/f"{mode}-{label}-ocr.log").write_text(" ".join(w for w,_ in tokens)+"\n")
            print(mode,label,"visible:",", ".join(required),flush=True)
            return tokens
        time.sleep(.3)
    raise AssertionError(f"{label} missing {required}; visible: {[w for w,_ in tokens]}")

def tap(tokens,label):
    coordinates=bounds(tokens,label)
    if not coordinates: raise AssertionError(f"no visible touch target {label}")
    subprocess.run(["adb","shell","input","tap",*(str(i) for i in coordinates)],check=True)
    time.sleep(.45)

workshop=wait_screen("workshop-visual","agent workshop","done","connect chatgpt")
if not bounds(workshop,"continue with chatgpt"): tap(workshop,"connect chatgpt")
account=wait_screen("account","agent workshop","continue with chatgpt","manage usage","done")
tap(account,"done")
home=wait_screen("my-tools","my tools","installed tools","connect agent")
tap(home,"connect agent")
wait_screen("reopened","agent workshop","connect chatgpt","done")
current.unlink(missing_ok=True)
