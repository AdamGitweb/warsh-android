#!/usr/bin/env python3
"""Join the two keystore parts from the build environment, restore the base64 padding, write keys/warsh2.p12.
Prints only the file size, never the value."""
import os, base64
env = os.environ
s = ''.join(env[k] for k in ('WARSH_KEYSTORE_B64_1', 'WARSH_KEYSTORE_B64_2'))
s = ''.join(s.split())
s += '=' * (-len(s) % 4)
os.makedirs('keys', exist_ok=True)
fd = os.open('keys/warsh2.p12', os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, 'wb') as f:
    f.write(base64.b64decode(s, validate=True))
print('key file:', os.path.getsize('keys/warsh2.p12'), 'bytes')
# structure check: the outer DER SEQUENCE length must match the file size
b = open('keys/warsh2.p12', 'rb').read()
if b[0] == 0x30 and b[1] & 0x80:
    n = b[1] & 0x7f
    total = 2 + n + int.from_bytes(b[2:2 + n], 'big')
else:
    total = 2 + b[1]
print('DER outer length', total, 'file', len(b), 'OK' if total == len(b) else 'MISMATCH (value damaged or cut)')
