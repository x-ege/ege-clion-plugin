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


SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '292ed340b58149101659076b2e2b4f85ef7d376f43742067a5bd5305747a3ab5', 'ege_bundle/lib/codeblocks/libgraphics.a': '0e334f1dd9777fc6dcbb68208ceb76718091b66d21ce7e1d3b00158a32453475', 'ege_bundle/lib/linux/x86_64/libgraphics.a': 'dcbe10b7028be2d61d4c1334110408bfb335a4a19a8e6656b9429c9ef40bef37', 'ege_bundle/lib/macOS/libgraphics.a': 'ba9918add040b9dcb7db3d5649d888f4fcc84595b93dd2da6bcdfb333a0601c2', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '4eec922a4b2b9ac99c07b66a4127569c4f4375f642df2ed200117983a9ff91a3', 'ege_bundle/lib/mingw64/libgraphics.a': '6375842e866079d17c53f895083a551c8c043451d4990036416841b8ba6eba78', 'ege_bundle/lib/msvc/x64/graphics.lib': '7fb4a30be14d3cac4ac0c0bb9095ecb65362b661304bb40f6181354cbfae07e6', 'ege_bundle/lib/msvc/x64/graphicsd.lib': 'a2ff6941c8b758829ee60ac8c0e32b0b93d749c34701b6b084b08c2b4d6267e7', 'ege_bundle/lib/msvc/x86/graphics.lib': '351eee10bc25eedb86919e4e50613dd23461067c0eace14bb784e0fd1e19fc53', 'ege_bundle/lib/msvc/x86/graphicsd.lib': '385b4a50c6288ad6403c24915373ca739b01155cad0019316817b141683d189a', 'ege_bundle/lib/redpanda/libgraphics.a': 'ff2c73f0fa377a483f3462da12a62e8a897e9d0760f76e4417fbf839adfe6bc0'}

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
