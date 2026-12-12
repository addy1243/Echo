"""Bind VideoLAN's split Windows symbols to the exact DLLs before examining build paths."""
from pathlib import Path
import hashlib, json, re, subprocess, tempfile, zipfile, zlib

root = Path('build/vlc-review')
inventory = json.loads(Path('licenses/desktop-runtime/vlc-3.0.24-windows-plugins.json').read_text())
archive = root / inventory['archive']
if hashlib.file_digest(archive.open('rb'), 'sha256').hexdigest() != inventory['archive_sha256']:
    raise ValueError("Wrong Windows VLC archive")
symbols = {p.name:p for p in (root/'symbols').rglob('*.dbg')}
report = {}
directories = set()
with zipfile.ZipFile(archive) as binary, tempfile.TemporaryDirectory() as tmp:
    for name in ['libvlc.dll','libvlccore.dll'] + [i['path'] for i in inventory['files'] if i['path'].endswith('.dll')]:
        target = Path(tmp)/'input.dll'
        target.write_bytes(binary.read('vlc-3.0.24/'+name))
        link = Path(tmp)/'link'
        link.unlink(missing_ok=True)
        subprocess.run(['objcopy','--dump-section','.gnu_debuglink='+str(link),str(target)],check=True)
        raw = link.read_bytes()
        debug = symbols[raw.split(b'\0')[0].decode()]
        crc = int.from_bytes(raw[-4:],'little')
        if zlib.crc32(debug.read_bytes()) != crc:
            raise ValueError(name+' symbol CRC mismatch')
        paths=set()
        proc = subprocess.Popen(['objdump','--dwarf=info',str(debug)],stdout=subprocess.PIPE,stderr=None)
        for line in proc.stdout:
            if b'DW_AT_comp_dir' not in line: continue
            path = line.decode(errors='replace').strip().split(': ')[-1].replace('\\','/')
            paths.add(path)
        if proc.wait():
            data = subprocess.check_output(["strings", str(debug)])
            paths.update(m.decode() for m in re.findall(rb"/builds/[^ \n]+/contrib/contrib-win64/[a-zA-Z0-9_.+-]+",data))
            print("Recovered paths",name,sorted(paths))
            if not paths: raise ValueError(name)
        report[name] = {'crc32':format(crc,'08x'),'directories':sorted(paths)}
        directories.update(paths)
if len(report)!=362: raise ValueError('Incomplete native coverage')
print('Matched DLL symbol sets:',len(report),'unique build paths:',len(directories))
for path in sorted(directories):
    if 'contrib' in path or 'mingw' in path or 'gcc' in path: print(path)
(root/'linked-sources.json').write_text(json.dumps(report,indent=2)+'\n')
