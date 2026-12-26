"""Shared source-only asset and archive-entry validation."""
import re
import hashlib
from pathlib import PurePosixPath

BINARY_SUFFIXES = {'.a', '.lib', '.dll', '.exe', '.o', '.obj', '.lo', '.so', '.dylib',
                   '.bc', '.pch', '.gch', '.pdb', '.res', '.exp', '.ilk', '.idb'}
BINARY_MAGIC = (b'MZ', b'!<arch>\n', b'\x7fELF', b'BC\xc0\xde', b'\xde\xc0\x17\x0b',
                b'\xfe\xed\xfa\xce', b'\xce\xfa\xed\xfe', b'\xfe\xed\xfa\xcf', b'\xcf\xfa\xed\xfe',
                b'\xca\xfe\xba\xbe', b'\xbe\xba\xfe\xca', b'\xca\xfe\xba\xbf', b'\xbf\xba\xfe\xca',
                b'\x00\x00\xff\xff')  # COFF bigobj header


def validate_path(name):
    if (not name or name.startswith('/') or any(c in name for c in '\\:\x00\r\n') or
            any(part in {'', '.', '..'} for part in name.split('/'))):
        raise ValueError(f'Unsafe asset path: {name!r}')


def required_resources(data):
    names = data.decode('utf-8').split('\n')
    if names[-1] == '':
        names.pop()
    if not names:
        raise ValueError('Empty required-resource list')
    required = set()
    for name in names:
        validate_path(name)
        if not name.startswith(('ege_src/', 'ege_bundle/', 'cmake_template/', 'ege_demos/')):
            raise ValueError(f'Invalid required-resource path: {name}')
        if name in required:
            raise ValueError(f'Duplicate required-resource: {name}')
        required.add(name)
    return required


def check_required_resources(data, available):
    missing = required_resources(data) - set(available)
    if missing:
        raise ValueError(f'Missing required resources: {sorted(missing)}')

SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '16e12bbde5c53a3fa7b6fd0022b8c7a0c6cf4510ecf318177b78a8474988d330', 'ege_bundle/lib/codeblocks/libgraphics.a': 'bd4d1c71faa563b7a4c0495afa1af8f446b3fae5e68fcaa40ba5cb4dcec43d77', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '8b75f56cd549ca07492775b4dfa6b9c9be4914ebd376301e4194c77886cc82aa', 'ege_bundle/lib/macOS/libgraphics.a': '34194e7bf766f4129da67bc28c598645427e87b03b50d3a63e1f48fd7b164191', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '9629d1ffe19e4a9716cd8913dcad472342c550d5d69cd4d6d6171454b6f04003', 'ege_bundle/lib/mingw64/libgraphics.a': 'bc2cad29bbaf25ea2e8d5ee8da2fc87d161e7a34056101b332432e7a3ad0c3b9', 'ege_bundle/lib/msvc/x64/graphics.lib': '383cbc10a7acc8653fab028dea14136ff2699d367f298db7e6dedf91c7d5fa0b', 'ege_bundle/lib/msvc/x64/graphicsd.lib': 'f8bedb44ceb21cf8891b381d7508d303c750ee96090af665a3a06a3f3edcbb01', 'ege_bundle/lib/msvc/x86/graphics.lib': 'db01a59b8b42a9b3548813cfb72736ed9253e16332e58ad7119cad1bfc003015', 'ege_bundle/lib/msvc/x86/graphicsd.lib': 'f3539fb15a4a1c5a7ff587da851fc264aef04adb2e1532b910d527ce0f4739a5', 'ege_bundle/lib/redpanda/libgraphics.a': '1b5ebf59b198609afe4f5fc04323d14410b43a0c17bf09438d22390cab3dbc01'}

def validate_asset(name, data=None):
    validate_path(name)
    canonical = name.removeprefix('assets/')
    if canonical in SDK_ARCHIVES:
        if data is not None and hashlib.sha256(data).hexdigest() != SDK_ARCHIVES[canonical]:
            raise ValueError(f'SDK archive checksum mismatch: {name}')
        return
    if PurePosixPath(name).suffix.lower() in BINARY_SUFFIXES or re.search(r'\.so(?:\.\d+)+$', name.lower()):
        raise ValueError(f'Unexpected compiled asset: {name}')
    if data is None:
        return
    # Standard COFF object headers have a machine ID and no optional header.
    coff = (len(data) >= 20 and int.from_bytes(data[:2], 'little') in {0x14c, 0x8664, 0xaa64, 0x1c4}
            and 0 < int.from_bytes(data[2:4], 'little') < 4096 and data[16:18] == b'\x00\x00')
    if data.startswith(BINARY_MAGIC) or coff:
        raise ValueError(f'Unexpected compiled asset signature: {name}')
