"""Make (and verify) a patch that rebuilds NEW.apk from OLD.apk: patch.py old new out"""
import gzip, hashlib, struct, sys, zipfile

def entries(path, data):
    for info in zipfile.ZipFile(path).infolist():
        name, extra = struct.unpack_from("<HH", data, info.header_offset + 26)
        start = info.header_offset + 30 + name + extra
        if info.compress_size >= 64:
            yield start, info.compress_size

old_path, new_path, out_path = sys.argv[1:]
old, new = open(old_path, "rb").read(), open(new_path, "rb").read()
known = {hashlib.sha256(old[s:s + n]).digest(): s for s, n in entries(old_path, old)}
ops, at = [], 0
for start, size in sorted(entries(new_path, new)):
    source = known.get(hashlib.sha256(new[start:start + size]).digest())
    if source is None:
        continue
    if start > at:
        ops.append(("data", new[at:start]))
    ops.append(("copy", source, size))
    at = start + size
ops.append(("data", new[at:]))

with gzip.open(out_path, "wb") as out:
    out.write(b"YZP1" + struct.pack(">q", len(new)) + hashlib.sha256(new).digest())
    for op in ops:
        if op[0] == "copy":
            out.write(struct.pack(">bqi", 1, op[1], op[2]))
        else:
            out.write(struct.pack(">bi", 2, len(op[1])) + op[1])
    out.write(b"\0")

check = b"".join(old[o[1]:o[1] + o[2]] if o[0] == "copy" else o[1] for o in ops)
assert check == new, "patch does not rebuild the new APK"
print(f"patch: {len(open(out_path, 'rb').read()) / 1048576:.1f} MB")
