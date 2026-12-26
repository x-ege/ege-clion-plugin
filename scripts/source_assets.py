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


SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '422febbe5d5d4ba6fb98708c18586cf4108b83f217c76bbace9d2c44abb22f25', 'ege_bundle/lib/codeblocks/libgraphics.a': 'a9fb5600aa7e716da71a608131fe5d6dc67a9d281155219419aaf4182cc7ed5b', 'ege_bundle/lib/linux/x86_64/libgraphics.a': '8a37d637cb81ba3e3df2091d9f21359b6ce2a9e0996b217b3a3ebb9bd8065981', 'ege_bundle/lib/macOS/libgraphics.a': '201739a3cf0dbfa1f71e95bf0e8870625805853365e37ae24894d722fe909ffa', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '4eec922a4b2b9ac99c07b66a4127569c4f4375f642df2ed200117983a9ff91a3', 'ege_bundle/lib/mingw64/libgraphics.a': 'cea2842070575276061dc309464dc30039e5a4a7774a796c9016f23c6debedaa', 'ege_bundle/lib/msvc/x64/graphics.lib': 'd5562ff49b7f0bb2464d8e47f82f96bb06fa4238fa67c3ba886b9aeca4626bec', 'ege_bundle/lib/msvc/x64/graphicsd.lib': 'f1bcb0b8fa81cdc10cd35a2a197c89f6a4e57b73a4cd57131b5fb1f9c5acf16e', 'ege_bundle/lib/msvc/x86/graphics.lib': '87442c181408e236c21ec0d68d6ab41915361e67a4525e9f63cc0217d83cadff', 'ege_bundle/lib/msvc/x86/graphicsd.lib': '0b97ddc61cc1d936366ce37ce9427d41bee58c6da2c93a6d6eb0624d116f0d9d', 'ege_bundle/lib/redpanda/libgraphics.a': 'cef8fbe2391fc253051c5319a1a2e313a282915553bd201e5a45b98b403ea01b'}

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
