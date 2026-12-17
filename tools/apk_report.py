#!/usr/bin/env python3
"""Per-file list of the APK and its runtime dependencies checked against OSV advisories."""
import sys, re, json, zipfile, hashlib, datetime, urllib.request
apk, tree = sys.argv[1], sys.argv[2]
z = zipfile.ZipFile(apk)
with open(apk + '.files.txt', 'w') as f:
    for i in sorted(z.infolist(), key=lambda i: i.filename):
        f.write(f"{hashlib.sha256(z.read(i)).hexdigest()} {i.file_size} {i.filename}\n")
coords = sorted(set(re.findall(r'([A-Za-z0-9_.\-]+:[A-Za-z0-9_.\-]+):(?:[^ ]+ -> )?([0-9][A-Za-z0-9_.\-]*)', open(tree).read())))
q = {"queries": [{"package": {"ecosystem": "Maven", "name": c}, "version": v} for c, v in coords]}
r = json.load(urllib.request.urlopen(urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps(q).encode(), {"Content-Type": "application/json"}), timeout=60))
out = ["Runtime dependencies (releaseRuntimeClasspath) and OSV advisories, checked " + datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"), ""]
bad = 0
for (c, v), res in zip(coords, r["results"]):
    ids = [x["id"] for x in res.get("vulns", [])]; bad += bool(ids)
    out.append(f"{c}:{v}  " + (", ".join(ids) if ids else "no known advisories"))
out += ["", f"{len(coords)} dependencies, {bad} with advisories"]
open(apk + '.deps.txt', 'w').write("\n".join(out) + "\n"); print("\n".join(out))
