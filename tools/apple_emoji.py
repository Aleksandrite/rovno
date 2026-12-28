"""Install Apple artwork for built-in or custom category icons from an authorized archive."""
from pathlib import Path
import argparse
import re
import tarfile

parser=argparse.ArgumentParser()
parser.add_argument('archive',type=Path)
parser.add_argument('--all',action='store_true',help='Include custom category emoji, not just built-in icons')
args=parser.parse_args()
root=Path(__file__).resolve().parents[1]/'app/src/main'
out=root/'assets/apple'
out.mkdir(parents=True,exist_ok=True)
keys=set()
for file in (root/'java/ru/rovno/finance').glob('*.kt'):
    for symbol in re.findall(r'"([^"\s]{1,6})"',file.read_text(encoding="utf-8")):
        keys.add('-'.join(f'{ord(c):04x}' for c in symbol if ord(c)!=0xfe0f))
with tarfile.open(args.archive,mode='r|*') as archive:
    for entry in archive:
        match=re.fullmatch(r'package/img/apple/64/([0-9a-f]{4,6}(?:-[0-9a-f]{4,6})*)\.png',entry.name)
        if not match or not entry.isfile() or entry.size>65536: continue
        key='-'.join(code for code in match[1].split('-') if code!='fe0f')
        if not key or (not args.all and key not in keys): continue
        image=archive.extractfile(entry).read()
        if image.startswith(b'\x89PNG\r\n\x1a\n'):
            (out/(key+'.png')).write_bytes(image)
print(len(list(out.glob("*.png"))),"emoji")
