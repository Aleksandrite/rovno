"""Install local Apple artwork for the app's built-in emoji. Supply an authorized archive."""
from pathlib import Path
import re,sys,tarfile
root=Path(__file__).resolve().parents[1]/'app/src/main'
out=root/'assets/apple'
out.mkdir(parents=True,exist_ok=True)
symbols=set()
for file in (root/'java/ru/rovno/finance').glob('*.kt'):
    symbols.update(re.findall(r'"([^"\s]{1,6})"',file.read_text(encoding="utf-8")))
with tarfile.open(sys.argv[1]) as archive:
    for symbol in sorted(symbols):
        if ord(symbol[0])<0x2000: continue
        key='-'.join(f'{ord(c):04x}' for c in symbol if ord(c)!=0xfe0f)
        for name in (key,key+'-fe0f'):
            try:
                entry=archive.getmember('package/img/apple/64/'+name+'.png')
            except KeyError:
                continue
            if entry.isfile() and entry.size<=65536:
                (out/(key+'.png')).write_bytes(archive.extractfile(entry).read())
            break
print(len(list(out.glob("*.png"))),"emoji")
