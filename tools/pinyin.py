"""Regenerate the offline syllable index with ICU 70 (libicui18n70). Run from project root."""
import ctypes as ct
from collections import defaultdict
from pathlib import Path
import re
import unicodedata

icu = ct.CDLL("libicui18n.so.70")
error = ct.c_int32()
icu.utrans_open_70.restype = ct.c_void_p
trans = ct.c_void_p(icu.utrans_open_70(b"Han-Latin", 0, None, 0, None, ct.byref(error)))
assert trans.value and error.value <= 0
groups = defaultdict(list)
for start, stop in [(0x3400, 0x4DC0), (0x4E00, 0xA000)]:
    for cp in range(start, stop):
        data = (ct.c_uint16 * 32)(cp)
        size = ct.c_int32(1)
        end = ct.c_int32(1)
        icu.utrans_transUChars_70(trans, data, ct.byref(size), 32, 0, ct.byref(end), ct.byref(error))
        assert error.value <= 0
        syllable = ''.join(chr(n) for n in data[:size.value])
        plain = unicodedata.normalize("NFD", syllable).replace("u\u0308", "v")
        plain = ''.join(ch for ch in plain if not unicodedata.combining(ch))
        if re.fullmatch("[a-z]+", plain):
            groups[plain].append(chr(cp))
icu.utrans_close_70(trans)
assert "张" in groups["zhang"] and "吕" in groups["lv"]
out = Path("app/src/main/resources/jiujian-pinyin.txt")
out.write_text(''.join(k + " " + ''.join(groups[k]) + "\n" for k in sorted(groups)), encoding="utf8")
print(len(groups), sum(map(len, groups.values())))
