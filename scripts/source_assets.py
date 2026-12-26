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


SDK_ARCHIVES = {'ege_bundle/lib/clion/libgraphics.a': '46aec0b916a8a29a169c3db3a2bd080093166c480899781e89f90d1fef7020b3', 'ege_bundle/lib/codeblocks/libgraphics.a': '40307794bf82810ad6741a0c22016f0b0b13e05c8913137148f27afa0f3bb0bc', 'ege_bundle/lib/linux/x86_64/libgraphics.a': 'c6a8e698414582ec9e4aec2087501355fb9699540843eae781f3e3ef822a495b', 'ege_bundle/lib/macOS/libgraphics.a': '1ea472326f507633449200e3c6b123b60c89a62352774cb451f3881db2fbe20e', 'ege_bundle/lib/mingw-w64-debian/libgraphics.a': '50c439e4abc3f2879dcaf0f59038323e6d0ffcfef2f2a3584660b89bf9cc564c', 'ege_bundle/lib/mingw64/libgraphics.a': '12394cb91eebfcda12dd88e15e61a62f61377fa9f998b8a99f91a07415fd1cb5', 'ege_bundle/lib/msvc/x64/graphics.lib': '1c4515075947b0a3db40f3841736f0c1220d9c183370463ab377d4feb5fcf8cd', 'ege_bundle/lib/msvc/x64/graphicsd.lib': '879c7a28ed1724dd385c8ac7cbaa490768e18b379f9e33d79de852b9b588a3ec', 'ege_bundle/lib/msvc/x86/graphics.lib': '121c8f92af2a059c3ea2b2eb08bf1bd8a8e53bd42678ac246eb75ac47dd604a0', 'ege_bundle/lib/msvc/x86/graphicsd.lib': '5630137fc3bf13a5af210cb451cf39d86b7f6abd1aa9dc65a8c6c83c655ffae9', 'ege_bundle/lib/redpanda/libgraphics.a': '6423f22fe79d00086476355cb1fd14a04a81d19ea34d8b6875c68b8427e55b6c'}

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
