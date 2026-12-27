"""Evaluate actual display frames and settled screenshots from the external Android device."""
from pathlib import Path
import csv, json, statistics, subprocess, sys

root, enforce = Path(sys.argv[1]), sys.argv[2] == "assert"
w, h = 96, 170

def measure(raw):
    def region(x1,y1,x2,y2):
        data = b''.join(raw[y*w+x1:y*w+x2] for y in range(y1,y2))
        return int(statistics.median(data)), round(sum(x>=175 for x in data)/len(data), 3)
    body, bright = region(4,8,92,157)
    status, _ = region(6,1,90,4)
    nav, _ = region(6,165,90,169)
    return {"body":body, "bright_fraction":bright, "status":status, "nav":nav}

def frames(path):
    proc = subprocess.Popen(["ffmpeg","-nostdin","-hide_banner","-loglevel","error","-i",str(path),
        "-vf",f"scale={w}:{h}:flags=area","-vsync","0","-threads","1","-f","rawvideo","-pix_fmt","gray","-"],stdout=subprocess.PIPE)
    with proc.stdout:
        while raw := proc.stdout.read(w*h):
            if len(raw)!=w*h: raise ValueError(f"partial frame {path}")
            yield measure(raw)
    if proc.wait(): raise ValueError(f"could not decode {path}")

errors, summary = [], {}
for mode in ["dark","light"]:
    images = {}
    for name in ("settings","workshop","account","my-tools","reopened"):
        path=root / f"{mode}-{name}.png"
        if not path.exists():
            errors.append(f"missing {path.name}")
            continue
        values=next(iter(frames(path)))
        images[name]=values
        if mode=="dark" and (values["body"]>115 or values["status"]>125 or values["nav"]>125):
            errors.append(f"{path.name} unexpectedly light: {values}")
        if mode=="light" and values["body"]<135:
            errors.append(f"{path.name} unexpectedly dark: {values}")
    video = root / f"{mode}-entry.mp4"
    series = list(frames(video)) if video.exists() else []
    if not series: errors.append(f"no recorded {mode} frames")
    flash=[]
    for i,val in enumerate(series):
        if mode=="dark" and (val["body"]>125 or val["bright_fraction"]>.42 or val["status"]>145 or val["nav"]>145):
            flash.append((i,val))
    if flash:
        errors.append(f"{len(flash)} dark-theme frames showed a light surface/bar; first={flash[:3]}")
    if series:
        with (root/f"{mode}-frames.csv").open("w") as out:
            writer=csv.DictWriter(out,["frame",*series[0]])
            writer.writeheader()
            for i,val in enumerate(series): writer.writerow({"frame":i,**val})
    summary[mode]={"screens":images,"captured_frames":len(series),"bright_frames":len(flash),
        "max_body_median":max((f["body"] for f in series),default=None),
        "max_status_median":max((f["status"] for f in series),default=None),
        "max_nav_median":max((f["nav"] for f in series),default=None)}
summary["observations"]=errors
(root/"analysis.json").write_text(json.dumps(summary,indent=2)+"\n")
print(json.dumps(summary,ensure_ascii=False,indent=2))
if errors and enforce: sys.exit(1)
