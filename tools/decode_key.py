#!/usr/bin/env python3
"""Join the two keystore parts from the build environment, restore base64 padding, write keys/warsh2.p12.
If the plain join does not give a well-formed PKCS12 (outer DER length == file size), try the
common split mistake: the two parts overlap by k characters. Prints only sizes and k, never the value."""
import os, base64, binascii

env = os.environ
p1 = ''.join(env['WARSH_KEYSTORE_B64_1'].split())
p2 = ''.join(env['WARSH_KEYSTORE_B64_2'].split())


def der_ok(b):
    if len(b) < 4 or b[0] != 0x30:
        return False
    if b[1] & 0x80:
        n = b[1] & 0x7f
        total = 2 + n + int.from_bytes(b[2:2 + n], 'big')
    else:
        total = 2 + b[1]
    return total == len(b)


def dec(s):
    s = s.rstrip('=')
    s += '=' * (-len(s) % 4)
    try:
        return base64.b64decode(s, validate=True)
    except (binascii.Error, ValueError):
        return b''


found = None
for k in range(0, 600):
    for label, s in (('overlap-cut-part2-start', p1 + p2[k:]), ('overlap-cut-part1-end', (p1[:-k] if k else p1) + p2)):
        b = dec(s)
        if b and der_ok(b):
            found = (label, k, b)
            break
    if found:
        break

print('part lengths', len(p1), len(p2))
if not found:
    print('no join gives a well-formed keystore: the stored value itself is damaged')
    raise SystemExit(1)
label, k, b = found
print('join', label, 'k =', k, '-> key file', len(b), 'bytes, DER length OK')
os.makedirs('keys', exist_ok=True)
fd = os.open('keys/warsh2.p12', os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, 'wb') as f:
    f.write(b)
