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

SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '44cdc4d050390bd5a18342e47c219907cfb5501320c5450a6efcd2ebb86a3235', 'ege_bundle/lib/codeblocks/libgraphics.a': '92a145849f57615528c1a93c6333e8679f2ae75ebe116ddfbd96601cdb22352d', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '6e23acf31193a1d904c80d4463ffa466b9f3125168c5576ab48b8004ffb57de0', 'ege_bundle/lib/macOS/libgraphics.a': '3862c6884d24139b6b855300f461e3d4f6c803bb191e4470c51e757b2a820a81', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '48cb97cc4f57b97ffe4b8567a99da63d0a36d0c64a463d7f60cc81ad6187a32f', 'ege_bundle/lib/mingw64/libgraphics.a': '92fc5bf07d8410883ef6e477fc8a2fb3d6d6c3a854df18160ae64233e79b5b06', 'ege_bundle/lib/msvc/x64/graphics.lib': '4bf9a518de7fdbd2060f04683ed4f18e68c631a0c28764470251ad34678fc952', 'ege_bundle/lib/msvc/x64/graphicsd.lib': '8b044687659d88cf23092d7eb738644b363b01a667ce74a1c2798a17594b0a9a', 'ege_bundle/lib/msvc/x86/graphics.lib': 'ab9e7a4899ee33b956c5cdf80596beeb5b29c812b842b82e0b01cf6d9be800ca', 'ege_bundle/lib/msvc/x86/graphicsd.lib': 'fd49b414208452b3e25f1e5503dc2713db07ea5e747ad3f0ff1dfeaf66465b90', 'ege_bundle/lib/redpanda/libgraphics.a': '62cb2112cf936ff81b14aa0e00c04025a5e0310f772cce9493544132f2d9711f'}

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
