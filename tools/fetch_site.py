#!/usr/bin/env python3
"""Download the web app from its Pages address and check every file against site-files.sha256.
Any missing or changed file stops the build."""
import sys, os, hashlib, urllib.request, urllib.parse, concurrent.futures as cf
base, listfile, out = sys.argv[1].rstrip('/'), sys.argv[2], sys.argv[3]
if not base.startswith('https://') or not base.endswith('.pages.dev'):
    sys.exit('site must be an https://*.pages.dev address')
items = [l.rstrip('\n').split('  ', 1) for l in open(listfile) if l.strip()]
def get(item):
    want, path = item
    if '..' in path.split('/') or path.startswith('/'):
        raise SystemExit('bad path ' + path)
    url = base + '/' + urllib.parse.quote(path)
    if path.endswith('index.html'):
        url = url[:-len('index.html')]
    elif path.endswith('.html'):
        url = url[:-5]
    for attempt in range(3):
        try:
            data = urllib.request.urlopen(urllib.request.Request(url, headers={'Accept-Encoding': 'identity', 'User-Agent': 'warsh-android-build/1.0'}), timeout=60).read()
            break
        except Exception as e:
            err = e
    else:
        return path + ': ' + str(err)
    if hashlib.sha256(data).hexdigest() != want:
        return path + ': sha256 mismatch'
    dest = os.path.join(out, path)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    open(dest, 'wb').write(data)
with cf.ThreadPoolExecutor(8) as ex:
    bad = [r for r in ex.map(get, items) if r]
if bad:
    print('\n'.join(bad)); sys.exit(f'{len(bad)} files failed')
print(f'{len(items)} files fetched and checked')
