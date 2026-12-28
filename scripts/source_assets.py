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

SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '2feafee49cb1d954175ed07601949735dc70b08281db8c5637297e887bc10960', 'ege_bundle/lib/codeblocks/libgraphics.a': '78108492c65da8b8535f7ad7fc47c96ac2d19bc31fb548e7bc6155900ac37003', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '8b75f56cd549ca07492775b4dfa6b9c9be4914ebd376301e4194c77886cc82aa', 'ege_bundle/lib/macOS/libgraphics.a': '223e4f46b7f13d8daadc5396e9df65a92ffcadd3d162845f10b72acc03b57934', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '9629d1ffe19e4a9716cd8913dcad472342c550d5d69cd4d6d6171454b6f04003', 'ege_bundle/lib/mingw64/libgraphics.a': 'bc2cad29bbaf25ea2e8d5ee8da2fc87d161e7a34056101b332432e7a3ad0c3b9', 'ege_bundle/lib/msvc/x64/graphics.lib': '6bb644a1d01a2e0020352e27b3aea3170e27d6183aaded0d45763a36ef543858', 'ege_bundle/lib/msvc/x64/graphicsd.lib': '7a948044aa3452e25d38c650711a924e35f0def862547a651bb3868b2e9a7298', 'ege_bundle/lib/msvc/x86/graphics.lib': 'd70bc3db3754355ddb95cea804c36dedc0606d326e731ebc28401f875c8c9637', 'ege_bundle/lib/msvc/x86/graphicsd.lib': '15f97958b2701defda85be2bf158f4a8da9deda4f10f32d3523936e0591bd75a', 'ege_bundle/lib/redpanda/libgraphics.a': '27e7aa0bbbe213860916dd2cf95a575d78df115d7e9cfc21d7806d1c5f284cd7'}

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
