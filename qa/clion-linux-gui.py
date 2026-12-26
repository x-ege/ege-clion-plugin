"""Real CLion GUI QA on a disposable Xvfb display; never accept any license/terms."""
import csv
import io
import os
import re
import subprocess
import sys
import time
from pathlib import Path

out, root, pid = Path(sys.argv[1]), Path(sys.argv[2]), int(sys.argv[3])
log = out / "first-run.txt"

def say(s):
    print(s, flush=True)
    with log.open("a") as f:
        f.write(s + "\n")

def run(*args):
    return subprocess.check_output(args, text=True, stderr=subprocess.STDOUT)

def capture(name):
    shot = out / f"{name}.png"
    subprocess.run(["import", "-window", "root", str(shot)], check=True, timeout=15)
    words = run("tesseract", str(shot), "stdout", "--psm", "11", "tsv")
    rows = [r for r in csv.DictReader(io.StringIO(words), delimiter="\t")
            if r.get("text","").strip() and float(r["conf"]) >= 30]
    text = " ".join(r["text"] for r in rows)
    try:
        windows = run("wmctrl", "-l")
    except subprocess.CalledProcessError:
        windows = run("xwininfo", "-root", "-tree")
    return rows, text, windows

def phrase(rows, wanted):
    tokens = wanted.casefold().split()
    groups = {}
    for r in rows:
        key = (r["block_num"],r["par_num"],r["line_num"])
        groups.setdefault(key,[]).append(r)
    for group in groups.values():
        for i in range(len(group)-len(tokens)+1):
            part=group[i:i+len(tokens)]
            if [r["text"].casefold().strip("()") for r in part] != tokens:
                continue
            left = min(int(r["left"]) for r in part)
            top = min(int(r["top"]) for r in part)
            right = max(int(r["left"])+int(r["width"]) for r in part)
            bottom = max(int(r["top"])+int(r["height"]) for r in part)
            return (left+right)//2,(top+bottom)//2
    return None

# Explicit prompt, not "trial" alone (an anonymous-trial informational popup
# can be visible). We stop and report even if the user could choose an option.
BOUNDARY = re.compile(r'(?i)user agreement|license agreement|privacy policy|data sharing|terms and conditions|accept.{0,20}agreement|license activation|activate license|start trial|free 30.day trial|jetbrains account|sign in to|log in to|manage subscriptions')

def safe_capture(name):
    rows, text, windows = capture(name)
    say(f"{name}: visible windows: {windows.strip()}")
    if BOUNDARY.search(text+" "+windows):
        say("BLOCKED: first-run license/consent/authentication prompt observed. No action taken.")
        raise SystemExit(2)
    return rows,text,windows

def wait_for(name, condition, seconds):
    end = time.monotonic()+seconds
    while time.monotonic() < end:
        rows,text,windows = safe_capture(name)
        if condition(rows,text,windows):
            return rows,text,windows
        try: os.kill(pid,0)
        except ProcessLookupError:
            raise RuntimeError("IDE process exited before expected UI")
        time.sleep(3)
    raise RuntimeError(f"Expected UI not observed: {name}")

def click_text(rows, phrase_text):
    point=phrase(rows,phrase_text)
    if not point:
        raise RuntimeError(f"UI label missing or ambiguous: {phrase_text}")
    subprocess.run(["xdotool","mousemove",str(point[0]),str(point[1]),"click","1"],check=True)

def key(*keys):
    subprocess.run(["xdotool", "key", "--clearmodifiers", *keys], check=True)

rows,text,windows=wait_for("01-welcome",lambda r,t,w:phrase(r,"New Project") is not None and ("Welcome" in t or "Welcome" in w),120)
say("Welcome screen without activation prompt observed.")
click_text(rows,"New Project")
rows,text,windows=wait_for("02-new-project",lambda r,t,w:"Xege" in t or "XEGE" in t,45)
point=phrase(rows,"Xege") or phrase(rows,"XEGE")
if not point:
    raise RuntimeError("Verified Xege generator text but cannot safely target it")
subprocess.run(["xdotool","mousemove",str(point[0]),str(point[1]),"click","1"],check=True)
rows,text,windows=wait_for("03-xege-generator",lambda r,t,w:"prebuilt SDK" in t and "Demo Template" in t,30)
say("Actual Xege generator and source/prebuilt choices visible.")
# Preserve the default source mode and default Hello World. Enter a unique
# path only by clicking the actual Location field (label row).
loc=phrase(rows,"Location")
if not loc:
    raise RuntimeError("Location label not observed; no blind interaction")
# Search text on same row containing a visible filesystem path, not a guessed field.
pathrow=[r for r in rows if "/" in r["text"] and abs(int(r["top"])+int(r["height"])//2-loc[1])<24]
if not pathrow:
    raise RuntimeError("Could not identify visible project path on Location row")
r=pathrow[0]
subprocess.run(["xdotool","mousemove",str(int(r["left"])+max(12,int(r["width"])//2)),str(int(r["top"])+int(r["height"])//2),"click","1"],check=True)
key("ctrl+a")
project=root/"native wizard project"
subprocess.run(["xdotool","type",str(project)],check=True)
rows,text,windows=safe_capture("04-source-path")
if "native wizard project" not in text:
    raise RuntimeError("Project path entry not verified; no Create click")
click_text(rows,"Create")
say("Clicked Create in actual Xege default-source wizard.")
# Detect actual project and automatic CMake configure; never manually Reload.
end=time.monotonic()+180
ready=None
while time.monotonic()<end:
    rows,text,windows=safe_capture("05-cmake-autoload")
    candidates=list(project.glob("cmake-build-*/CMakeCache.txt")) if project.exists() else []
    for cache in candidates:
        c=cache.read_text(errors="replace")
        if "EGE_RESOLVED_BACKEND:INTERNAL=CAIRO" in c and (cache.parent/"build.ninja").is_file():
            ready=cache.parent
            break
    if ready:
        break
    time.sleep(3)
if not ready:
    raise RuntimeError("Automatic native CMake configure was not observed; no manual reload performed")
if not (project/"ege/src").is_dir() or not (project/"CMakeLists.txt").is_file():
    raise RuntimeError("Expected generated source-mode project missing")
say("Automatic CMake CAIRO configure succeeded; generation verified.")
# Only use standard IDE build/run shortcuts after observing project title.
if "native wizard project" not in windows:
    raise RuntimeError("IDE project window not verified")
key("ctrl+F9")
end=time.monotonic()+180
binary=None
while time.monotonic()<end:
    rows,text,windows=safe_capture("06-build")
    binary=next((p for p in ready.rglob("ege-demo") if p.is_file() and os.access(p,os.X_OK)),None)
    if binary:
        break
    time.sleep(3)
if not binary or binary.read_bytes()[:4]!=b"\x7fELF":
    raise RuntimeError("Actual IDE build did not produce native ELF")
say("Build from IDE generated a native ELF.")
key("shift+F10")
end=time.monotonic()+90
while time.monotonic()<end:
    rows,text,windows=safe_capture("07-run")
    # Confirm the built binary is actually running; distinct visible EGE
    # window and ELF process are both needed, not just a console.
    ps=run("ps","-eo","pid,args")
    alive=any(str(binary) in line for line in ps.splitlines())
    ege_windows=[x for x in windows.splitlines() if re.search(r'(?i)ege-demo|easy graphics|^.*\sEGE$',x) and "CLion" not in x]
    if alive and ege_windows:
        say("Actual IDE Run started native ELF and visible EGE window.")
        wid=ege_windows[0].split()[0]
        subprocess.run(["wmctrl","-ia",wid],check=True)
        key("space")
        time.sleep(2)
        if any(str(binary) in line for line in run("ps","-eo","pid,args").splitlines()):
            raise RuntimeError("Demo process did not close after keyboard input")
        say("PASS actual GUI default-source wizard -> automatic CMake -> IDE Build -> IDE Run -> key exit.")
        raise SystemExit(0)
    time.sleep(3)
raise RuntimeError("Native GUI Run/visible window not conclusively observed")
