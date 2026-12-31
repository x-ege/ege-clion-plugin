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

SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': 'aed024d2a0dbe1be07b37fce1f0e22f6e572fb1cc2355127a26a20eadbd4f53a', 'ege_bundle/lib/codeblocks/libgraphics.a': '2d34d56d59ac9b1858e8cd1f7a5c6f25285f75a9be8af1c2137fc4c031a1223d', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '0d2e433bdba5aee9dc8999d1bc927792793eaf24b3910a88d41583c1f849d1e3', 'ege_bundle/lib/macOS/libgraphics.a': 'ced7f51b8a7b4e574f73394c33fce1bb41dc15e640ff79c720103591e221e47f', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': 'c299e33fc0e341a3aa9a78bc76ec6f0f49312043941c08ead34ac52fe6895d98', 'ege_bundle/lib/mingw64/libgraphics.a': '3218a42829674c0a00fd63af72d818ab43ed4bbcc16645307041ea73683ff648', 'ege_bundle/lib/msvc/x64/graphics.lib': '4fd4410ba6cbf258b02bb9f1d23df5f6f60447df62ba0032bedae06deb6fdd27', 'ege_bundle/lib/msvc/x64/graphicsd.lib': '6b4dcf2c0e5db3e691af3d21ba3b32f6c365288d703fe6386cf244ab537ee56f', 'ege_bundle/lib/msvc/x86/graphics.lib': '99d1a609e75aab1220b1e98244a9dad7083bdeed157a27851f1a5dc10c84bd51', 'ege_bundle/lib/msvc/x86/graphicsd.lib': 'f04af856c628a1ddedbe10555c21a11548c77a8638826689704be9d362ac071c', 'ege_bundle/lib/redpanda/libgraphics.a': '999a610effcf589c4492b2d9109b5a97be1fda2f5c57097d59b3a0a9e9c54627'}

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
