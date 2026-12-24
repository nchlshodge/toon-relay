#!/usr/bin/env python3
"""Saturday Morning catalog builder + Fire TV capture helper (stdlib only).

Builds catalog/catalog.json: shows -> episodes (in order, with runtimes from TVMaze)
-> per-episode streaming-app links that you capture once.

Commands (run `python3 tools/catalog.py <cmd> -h` for details):
  add      "Show name" --service netflix     add a show and its episode list
  status                                     link coverage per show/season
  link     "Show" S1E3 <url-or-id>           attach a link to one episode
  fill     "Show" 2 <first-url-or-id>        guess a whole season from sequential IDs (Netflix)
  capture  "Show"                            walk through episodes missing links
  connect  192.168.1.20                      adb connect to the Fire TV
  detect                                     list streaming apps installed on the Fire TV
  test     "Show" S1E3                       launch that episode on the Fire TV
  probe    netflix                           find which launch format works, then remember it
"""
import argparse, json, re, shlex, subprocess, sys, urllib.parse, urllib.request
from pathlib import Path

CATALOG = Path(__file__).resolve().parent.parent / "catalog" / "catalog.json"
TVMAZE = "https://api.tvmaze.com"

# Defaults are best guesses. `detect` checks the package names and `probe` verifies the URI format.
DEFAULT_SERVICES = {
    "netflix":  {"keywords": ["netflix"],  "package": "com.netflix.ninja",
                 "uris": ["https://www.netflix.com/watch/{id}?source=30"],  # verified; plain /watch/{id} only opens the app
                 "tap": [960, 540], "relaunch": True},
    "prime":    {"keywords": ["firebat", "avod", "primevideo"], "package": "com.amazon.firebat", "end_text": "next up in",
                 "uris": ["https://app.primevideo.com/detail?gti={id}", "https://watch.amazon.com/detail?asin={id}"],
                 "click": ["Resume", "Play"]},
    "disney":   {"keywords": ["disney"], "package": "com.disney.disneyplus",
                 "uris": ["https://www.disneyplus.com/play/{id}", "https://www.disneyplus.com/video/{id}"],
                 "profile": True, "profile_name": None, "relaunch": True, "end_text": "up next in"},
    "max":      {"keywords": ["wbd", "hbo"], "package": "com.hbo.hbonow", "end_text": "next episode",
                 "uris": ["https://play.hbomax.com/video/watch/{id}", "https://play.max.com/video/watch/{id}"],
                 "tap": [480, 540]},  # first profile tile on the Max profile screen (1920x1080)
    "hulu":     {"keywords": ["hulu"], "package": "com.hulu.plus",
                 "uris": ["https://www.hulu.com/watch/{id}"]},
    "tubi":     {"keywords": ["tubi"], "package": "com.tubitv.ott", "padding": 6, "end_text": "next episode",  # ads make episodes run long
                
                 "uris": ["https://tubitv.com/tv-shows/{id}", "https://tubitv.com/video/{id}"]},
    "paramount": {"keywords": ["cbs", "paramount"], "package": "com.cbs.ott", "padding": 5, "end_text": "watch credits",
                 "uris": ["https://www.paramountplus.com/shows/video/{id}/"],
                 "profile": True, "profile_name": None, "relaunch": False},
    "youtube":  {"keywords": ["youtube"], "package": "com.amazon.firetv.youtube",
                 "uris": ["https://www.youtube.com/watch?v={id}"]},
}

def load():
    if CATALOG.exists():
        return json.loads(CATALOG.read_text())
    return {"version": 1, "services": DEFAULT_SERVICES, "shows": []}

def save(c):
    CATALOG.parent.mkdir(parents=True, exist_ok=True)
    CATALOG.write_text(json.dumps(c, indent=1))

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "saturday-morning-catalog"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)

def find_show(c, name):
    n = name.lower()
    hits = [s for s in c["shows"] if n in s["name"].lower()]
    if len(hits) != 1:
        sys.exit(f"Need exactly one show matching '{name}', found {len(hits)}.")
    return hits[0]

def find_ep(show, code):
    m = re.fullmatch(r"[sS](\d+)[eE](\d+)", code)
    if not m: sys.exit("Episode must look like S1E3")
    s, e = int(m[1]), int(m[2])
    for ep in show["episodes"]:
        if ep["s"] == s and ep["e"] == e: return ep
    sys.exit(f"{show['name']} has no {code}")

def extract_id(service, text):
    """Pull an ID out of a pasted URL; a bare ID passes through unchanged."""
    t = text.strip()
    pats = {
        "netflix": [r"/watch/(\d+)", r"/title/(\d+)", r"^(\d+)$"],
        "prime":   [r"gti=(amzn1\.dv\.gti\.[\w.-]+)", r"/detail/([A-Z0-9]{10})", r"/dp/([A-Z0-9]{10})", r"^(amzn1\.dv\.gti\.[\w.-]+|B[A-Z0-9]{9})$"],
        "youtube": [r"[?&]v=([\w-]{11})", r"youtu\.be/([\w-]{11})", r"^([\w-]{11})$"],
        "disney":  [r"/(?:play|video)/([0-9a-f]{8}-[0-9a-f-]{27})", r"^([0-9a-f]{8}-[0-9a-f-]{27})$"],
        "max":     [r"/video/watch/([0-9a-f-]{36}(?::\w+)?)", r"^([0-9a-f-]{36})$"],
        "paramount": [r"/shows/video/([\w-]+)", r"^([\w-]{20,})$"],
        "tubi":    [r"/(?:tv-shows|video|movies)/(\d+)", r"^(\d+)$"],
    }.get(service, [r"/([\w.-]+)/?$"])
    for p in pats:
        m = re.search(p, t)
        if m: return m.group(1)
    return t  # unknown format: keep as typed so nothing is lost

# ---------- adb ----------
def adb(*args, check=True):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=30)
    except FileNotFoundError:
        sys.exit("adb not found. Install Android platform-tools first.")
    if check and r.returncode != 0:
        sys.exit(r.stderr.strip() or r.stdout.strip() or "adb failed")
    return r.stdout

def launch(svc, uri):
    # adb joins args into one shell string on the TV, so & ? etc. must be quoted.
    cmd = f"am start -a android.intent.action.VIEW -d {shlex.quote(uri)} -p {svc['package']}"
    return adb("shell", cmd, check=False)

# ---------- commands ----------
def cmd_add(a):
    c = load()
    if a.service not in c["services"]: sys.exit(f"Service must be one of {', '.join(c['services'])}")
    hits = get(f"{TVMAZE}/search/shows?q={urllib.parse.quote(a.name)}")
    if not hits: sys.exit("No shows found.")
    for i, h in enumerate(hits[:8]):
        s = h["show"]; print(f"[{i}] {s['name']} ({(s.get('premiered') or '?')[:4]}) {', '.join(s.get('genres', []))}")
    pick = int(input("Which one? ") or 0)
    sh = hits[pick]["show"]
    if any(x["tvmaze"] == sh["id"] for x in c["shows"]): sys.exit("Already in the catalog.")
    eps = [e for e in get(f"{TVMAZE}/shows/{sh['id']}/episodes") if e.get("number") is not None]
    eps.sort(key=lambda e: (e["season"], e["number"]))
    avg = sh.get("averageRuntime") or sh.get("runtime") or 22
    c["shows"].append({"tvmaze": sh["id"], "name": sh["name"], "service": a.service, "runtime": avg,
        "episodes": [{"s": e["season"], "e": e["number"], "name": e["name"],
                      "runtime": e.get("runtime") or avg, "link": None} for e in eps]})
    save(c); print(f"Added {sh['name']}: {len(eps)} episodes on {a.service}.")

def cmd_status(a):
    c = load()
    for s in c["shows"]:
        print(f"\n{s['name']}  [{s['service']}]")
        seasons = sorted({e["s"] for e in s["episodes"]})
        for n in seasons:
            eps = [e for e in s["episodes"] if e["s"] == n]
            have = sum(1 for e in eps if e["link"])
            ver = sum(1 for e in eps if e["link"] and e["link"].get("verified"))
            print(f"  Season {n}: {have}/{len(eps)} linked, {ver} verified")
    if not c["shows"]: print("No shows yet. Try: add \"Looney Tunes\" --service netflix")

def set_link(c, show, ep, text, source="manual"):
    ep["link"] = {"id": extract_id(show["service"], text), "source": source, "verified": False}

def cmd_link(a):
    c = load(); s = find_show(c, a.show); ep = find_ep(s, a.ep)
    set_link(c, s, ep, a.link); save(c); print(f"{a.ep}: {ep['link']['id']}")

def cmd_fill(a):
    c = load(); s = find_show(c, a.show)
    eps = [e for e in s["episodes"] if e["s"] == a.season]
    if not eps: sys.exit("No such season.")
    first = extract_id(s["service"], a.first)
    if not first.isdigit(): sys.exit("fill only works with numeric IDs (Netflix).")
    for i, ep in enumerate(eps):
        ep["link"] = {"id": str(int(first) + i), "source": "guessed", "verified": False}
    save(c); print(f"Guessed {len(eps)} IDs. Spot-check the last one: test \"{s['name']}\" S{a.season}E{eps[-1]['e']}")

def cmd_capture(a):
    c = load(); s = find_show(c, a.show)
    todo = [e for e in s["episodes"] if not e["link"] or e["link"]["source"] == "guessed"]
    print(f"{len(todo)} episodes need links. Paste a URL or ID, Enter to skip, q to stop.\n")
    for ep in todo:
        t = input(f"S{ep['s']}E{ep['e']} {ep['name']}: ").strip()
        if t == "q": break
        if t: set_link(c, s, ep, t); save(c)

def cmd_import(a):
    """Add a whole show from a text file of lines:  season|episode|link-or-id|minutes|title"""
    c = load()
    if a.service not in c["services"]: sys.exit(f"Service must be one of {', '.join(c['services'])}")
    eps = []
    for line in Path(a.file).read_text().splitlines():
        if not line.strip(): continue
        sn, en, link, mins, name = (line.split("|") + [""] * 5)[:5]
        eps.append({"s": int(sn), "e": int(en), "name": name.strip(), "runtime": int(mins or 22),
                    "link": {"id": extract_id(a.service, link), "source": "imported", "verified": False}})
    eps.sort(key=lambda e: (e["s"], e["e"]))
    c["shows"] = [x for x in c["shows"] if x["tvmaze"] != a.show_id]
    c["shows"].append({"tvmaze": a.show_id, "name": a.name, "service": a.service,
                       "runtime": eps[0]["runtime"], "episodes": eps})
    save(c); print(f"Imported {len(eps)} episodes of {a.name}.")

def cmd_connect(a): print(adb("connect", f"{a.ip}:5555"))

def cmd_detect(a):
    c = load(); out = adb("shell", "pm", "list", "packages")
    pk = [l.split(":", 1)[1].strip() for l in out.splitlines() if ":" in l]
    for name, svc in c["services"].items():
        found = [p for p in pk if any(k in p.lower() for k in svc["keywords"])]
        print(f"{name:8} configured={svc['package']:28} installed: {', '.join(found) or 'NOT FOUND'}")

def resolve(c, show, ep):
    svc = c["services"][show["service"]]
    if not ep["link"]: sys.exit("That episode has no link yet.")
    return svc, svc["uris"][0].format(id=ep["link"]["id"])

def cmd_test(a):
    c = load(); s = find_show(c, a.show); ep = find_ep(s, a.ep)
    svc, uri = resolve(c, s, ep)
    print("Launching:", uri); print(launch(svc, uri))
    if input("Did the right episode start playing? [y/n] ").lower().startswith("y"):
        ep["link"]["verified"] = True; save(c); print("Marked verified.")

def cmd_probe(a):
    c = load(); svc = c["services"][a.service]
    ex = input(f"Paste a {a.service} URL or ID for any episode you know: ")
    id_ = extract_id(a.service, ex)
    for i, tpl in enumerate(svc["uris"]):
        uri = tpl.format(id=id_); print(f"\nTrying: {uri}"); print(launch(svc, uri))
        if input("Did it play that episode? [y/n] ").lower().startswith("y"):
            svc["uris"].insert(0, svc["uris"].pop(i)); save(c)
            print(f"Saved. {a.service} will use: {tpl}"); return
    print("None worked. Tell Claude what the screen did, then we'll try other formats.")

def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    x = sub.add_parser("add"); x.add_argument("name"); x.add_argument("--service", required=True); x.set_defaults(f=cmd_add)
    sub.add_parser("status").set_defaults(f=cmd_status)
    x = sub.add_parser("link"); x.add_argument("show"); x.add_argument("ep"); x.add_argument("link"); x.set_defaults(f=cmd_link)
    x = sub.add_parser("fill"); x.add_argument("show"); x.add_argument("season", type=int); x.add_argument("first"); x.set_defaults(f=cmd_fill)
    x = sub.add_parser("capture"); x.add_argument("show"); x.set_defaults(f=cmd_capture)
    x = sub.add_parser("import"); x.add_argument("name"); x.add_argument("--service", required=True)
    x.add_argument("--file", required=True); x.add_argument("--show-id", type=int, required=True); x.set_defaults(f=cmd_import)
    x = sub.add_parser("connect"); x.add_argument("ip"); x.set_defaults(f=cmd_connect)
    sub.add_parser("detect").set_defaults(f=cmd_detect)
    x = sub.add_parser("test"); x.add_argument("show"); x.add_argument("ep"); x.set_defaults(f=cmd_test)
    x = sub.add_parser("probe"); x.add_argument("service"); x.set_defaults(f=cmd_probe)
    a = p.parse_args(); a.f(a)

if __name__ == "__main__":
    main()
