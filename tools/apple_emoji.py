"""Install Apple artwork for budget chat messages from an authorized archive."""
from pathlib import Path
import argparse
import re
import tarfile

parser=argparse.ArgumentParser()
parser.add_argument('archive',type=Path)
parser.add_argument('--all',action='store_true',help='Include all emoji for custom text')
args=parser.parse_args()
root=Path(__file__).resolve().parents[1]/'app/src/main'
out=root/'assets/apple'
out.mkdir(parents=True,exist_ok=True)
sources=root/'java/ru/rovno/finance'
messages='\n'.join(file.read_text(encoding="utf-8") for file in sources.glob('*.kt')
                   if 'Chat' in file.stem or file.stem=='ExtraMessages').replace('\ufe0f','')
with tarfile.open(args.archive,mode='r|*') as archive:
    for entry in archive:
        match=re.fullmatch(r'package/img/apple/64/([0-9a-f]{4,6}(?:-[0-9a-f]{4,6})*)\.png',entry.name)
        if not match or not entry.isfile() or entry.size>65536: continue
        key='-'.join(code for code in match[1].split('-') if code!='fe0f')
        if not key: continue
        if not args.all:
            try:
                symbol=''.join(chr(int(code,16)) for code in key.split('-'))
            except ValueError:
                continue
            if symbol not in messages: continue
        image=archive.extractfile(entry).read()
        if image.startswith(b'\x89PNG\r\n\x1a\n'):
            (out/(key+'.png')).write_bytes(image)
print(len(list(out.glob("*.png"))),"emoji")
