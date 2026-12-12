"""Restore hash-pinned sources for the Windows production build."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import zipfile

root = Path('build/release-source-inputs')
metadata = Path('licenses/desktop-runtime')


def digest(file):
    with file.open('rb') as data:
        return hashlib.file_digest(data, 'sha256').hexdigest()


def fetch(item):
    file = root / item['file']
    if 'revision' in item:
        rev = item['revision']
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(['git', 'init', '--quiet', '--bare', tmp], check=True)
            subprocess.run(['git', 'fetch', '--depth=1', item['urls'][0], rev], cwd=tmp, check=True)
            with file.with_suffix('').open('wb') as output:
                subprocess.run(['git', '-c', 'core.autocrlf=false', 'archive', '--format=tar', '--prefix='+file.name[:-7]+'/', rev],
                               cwd=tmp, stdout=output, check=True)
        if digest(file.with_suffix('')) != item['tar_sha256']:
            raise ValueError('Git source mismatch '+file.name)
        return
    for url in item['urls']:
        if file.exists() and digest(file) == item['sha256']:
            return
        result = subprocess.run(['curl.exe', '--proto', '=https', '--proto-redir', '=https', '--retry', '2',
                                 '--max-time', '400', '-fsSL', url, '-o', str(file)])
        if result.returncode == 0 and digest(file) == item['sha256']:
            return
    raise ValueError('Missing or changed '+file.name)


def restore():
    name = 'EchoMusic-source-0.2.9.1.zip'
    fetch(dict(file=name, urls=['https://github.com/addy1243/Echo/releases/download/v0.2.9.1/'+name],
               sha256='66c8acb4c916ec3d656724f5bfd47cf53d01dcd1c351d74f66fef72d127e7636'))
    prefix = 'EchoMusic-source/third-party-sources/'
    with zipfile.ZipFile(root/name) as archive:
        rows = json.loads(archive.read(prefix+'SOURCE_MANIFEST.json'))['sources']
        for row in rows:
            if 'file' in row:
                file = root / row['file']
                if file.parent != root:
                    raise ValueError('Unsafe path')
                file.write_bytes(archive.read(prefix+file.name))
                if digest(file) != row['sha256']:
                    raise ValueError(file.name)
        (root/'downloaded-sources.json').write_text(json.dumps(rows), encoding='utf8')
    (root/name).unlink()


if __name__ == '__main__':
    root.mkdir(parents=True, exist_ok=True)
    inputs = json.loads((metadata/'vlc-contrib.json').read_bytes())
    additional = [x for x in json.loads((metadata/'extra-source-inputs.json').read_bytes())
               if x['coordinate'] in ('org.videolan:vlc:3.0.24', 'org.gnu:gcc:6.4.0')]
    with ThreadPoolExecutor(max_workers=5) as pool:
        jobs = [pool.submit(restore)]
        jobs.extend(pool.submit(fetch, dict(x, urls=[x['url']])) for x in additional)
        jobs.extend(pool.submit(fetch, item) for item in inputs)
        errors = [str(job.exception()) for job in jobs if job.exception()]
        if errors:
            raise ValueError(errors)
    print('Restored previous source inputs, VLC and', len(inputs), 'contrib sources')
