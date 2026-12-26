#!/usr/bin/env python3
"""Import only the approved SDK payload from a clean, exact published Git checkout."""
import argparse
import hashlib
import subprocess
import tempfile
import shutil
from pathlib import Path

from package_ege_source import ROOT, ASSETS, MANIFEST, EGE_COMMIT, manifest, git
from source_assets import validate_path

SDK_COMMIT = '4ea909f8854cf578e2a4935166f3d1fbe889327c'
SDK_PATHS = ('include', 'lib', 'cmake', 'source-commit.txt', 'source-submodules.txt',
             'version.txt', 'artifact-provenance.json', 'component-provenance.json',
             'LICENSE', 'THIRD_PARTY_NOTICES.md', 'licenses', 'source')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('checkout', type=Path)
    sdk = parser.parse_args().checkout.resolve()
    assert git(sdk, 'rev-parse', 'HEAD') == SDK_COMMIT, 'Wrong SDK checkout'
    assert not git(sdk, 'status', '--porcelain', '--untracked-files=no'), 'SDK tracked files must be clean'
    assert (sdk / 'source-commit.txt').read_text().strip() == EGE_COMMIT, 'Wrong SDK core provenance'
    subprocess.run(['python3', str(sdk / 'scripts/sdk_artifacts.py'), '--sdk-root', str(sdk), 'verify'], check=True)
    listing = subprocess.check_output(['git', '--no-replace-objects', '-C', str(sdk), 'ls-tree', '-r', '-z',
                                       SDK_COMMIT, '--', *SDK_PATHS])
    hashes = {}
    with tempfile.TemporaryDirectory(prefix='sdk-', dir=ASSETS) as tmp:
        target = Path(tmp) / 'ege_bundle'
        for record in listing.split(b'\0'):
            if not record: continue
            metadata, raw_path = record.split(b'\t', 1)
            mode, kind, oid = metadata.split()
            name = raw_path.decode()
            validate_path(name)
            assert kind == b'blob' and mode in {b'100644', b'100755'}, f'Non-regular SDK asset: {name}'
            data = subprocess.check_output(['git', '--no-replace-objects', '-C', str(sdk), 'cat-file', 'blob', oid.decode()])
            path = target / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            if name.startswith('lib/') and path.suffix.lower() in {'.a', '.lib'}:
                hashes['ege_bundle/' + name] = hashlib.sha256(data).hexdigest()
        shutil.copy2(ASSETS / 'ege_src/3rdparty/ccap/LICENSE', target / 'CCAP-LICENSE')
        (target / 'sdk.properties').write_text(
            f'sdk.repository=https://github.com/x-ege/xege-sdk\nsdk.commit={SDK_COMMIT}\n')
        assert hashes, 'Missing verified SDK archives'
        previous = ASSETS / 'ege_bundle'
        if previous.exists(): shutil.rmtree(previous)
        shutil.move(target, previous)
    # Regenerate only the explicit binary allowlist. Every other compiled asset still fails.
    policy = ROOT / 'scripts/source_assets.py'
    start, rest = policy.read_text().split('SDK_ARCHIVES = ', 1)
    _, rest = rest.split('\n\ndef validate_asset', 1)
    policy.write_text(start + 'SDK_ARCHIVES = ' + repr(dict(sorted(hashes.items()))) + '\n\ndef validate_asset' + rest)
    # Reload because the policy has new hashes.
    subprocess.run(['python3', '-c', 'import package_ege_source as p; p.MANIFEST.write_text(p.manifest())'],
                   env={**__import__('os').environ, 'PYTHONPATH': str(ROOT / 'scripts')}, check=True)
    print(f'Imported {len(hashes)} approved native libraries from SDK {SDK_COMMIT}')


if __name__ == '__main__':
    main()
