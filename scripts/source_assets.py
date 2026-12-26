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


SDK_ARCHIVES = {'ege_bundle/lib/codeblocks/libgraphics.a': '8ad2aed096b47a058b7da447fec37f5626b46e84d8728f063ab732edb72b85dd', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '550081507d75ac7c422e33c20a740866be5b7801661ee324f98bb7fcdab2a211', 'ege_bundle/lib/macOS/libgraphics.a': 'd225f96bf65d242123e8e28ddcaa1e356dd1aedc710516da133632b3d2a90273', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': 'f006c93d3ceaee16b2bcddc6a313acd62ffcfb91a9bc717c681cecf367b8d5e3', 'ege_bundle/lib/mingw64/libgraphics.a': '97f682d56e03fc601250dac33ff4ac378309961631e56e855fe67ec7eb0ca9ab', 'ege_bundle/lib/msvc/x64/graphics.lib': '83d27a5e705698ae8a2f5ba4d7239f25edf630bf305d2b42f10092f3ae315761', 'ege_bundle/lib/msvc/x64/graphicsd.lib': '8b0fdbfc2cfb31749f9cdba4b9044eb5433021962f8d87298732a4bda7b5cf88', 'ege_bundle/lib/msvc/x86/graphics.lib': 'f7c63ed12637eb723daba9a823fa6f209bacf9167ef1e96d9ffc49a3fa35cd64', 'ege_bundle/lib/msvc/x86/graphicsd.lib': 'a872710b3d34228246bef375b163ba378f7ba99eabe52ecf547fa058331281c8', 'ege_bundle/lib/redpanda/libgraphics.a': '730a33d3058015e509e0aca0146d695fe9332061b2b199da338b47f962be250d'}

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
