"""Configure the actual templates with lightweight source/SDK targets.

The fixture SDK models the encoding-neutral wrapper contract; the pinned SDK
payload is untouched. Native compiler coverage remains in native_plugin_smoke.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


TEMPLATES = Path(__file__).resolve().parents[1] / 'assets/cmake_template'


class CMakeCharsetTest(unittest.TestCase):
    def configure(self, *, fresh, prebuilt, msvc):
        with tempfile.TemporaryDirectory(prefix='ege charset ') as temporary:
            root = Path(temporary)
            shutil.copyfile(TEMPLATES / 'ege-project.cmake', root / 'ege-project.cmake')
            for image in ('getimage.png', 'getimage.jpg'):
                (root / image).touch()
            (root / 'main.cpp').write_text('int main() { return 0; }\n')
            (root / 'macos-camera-info.plist').touch()
            ege = root / 'ege'
            ege.mkdir()
            if prebuilt:
                (ege / 'cmake').mkdir()
                (ege / 'cmake/EgeSDK.cmake').write_text(
                    'add_library(EGE::EGE INTERFACE IMPORTED GLOBAL)\n')
            else:
                (ege / 'CMakeLists.txt').write_text('add_library(xege INTERFACE)\n')

            # Exercise both branches without demanding a Windows compiler on
            # developer machines. These are configure-only property assertions.
            (root / 'compiler-fixture.cmake').write_text(
                f'set(MSVC {"TRUE" if msvc else "FALSE"})\n')
            include = 'include("${CMAKE_CURRENT_LIST_DIR}/ege-project.cmake")'
            if fresh:
                cmake = (TEMPLATES / 'CMakeLists_src.txt').read_text()
                cmake = cmake.replace(include, 'add_subdirectory(nested)\n' + include)
            else:
                cmake = '''
cmake_minimum_required(VERSION 3.13)
project(existing LANGUAGES C CXX)
add_executable(existing main.cpp)
target_compile_options(existing PRIVATE /utf-8)
add_subdirectory(nested)
''' + include + '\n'
            nested = root / 'nested'
            nested.mkdir()
            (nested / 'CMakeLists.txt').write_text(
                'add_executable(neutral ../main.cpp)\n'
                'add_executable(explicit ../main.cpp)\n'
                'target_compile_options(explicit PRIVATE /utf-8)\n')
            cmake += '''
function(assert_options target expected)
    get_property(actual TARGET ${target} PROPERTY COMPILE_OPTIONS)
    if(NOT "${actual}" STREQUAL "${expected}")
        message(FATAL_ERROR "${target}: expected '${expected}', got '${actual}'")
    endif()
endfunction()
assert_options(neutral "")
assert_options(explicit "/utf-8")
'''
            if fresh:
                expected = '/source-charset:utf-8' if msvc else ''
                cmake += f'assert_options(ege-demo "{expected}")\n'
                cmake += 'get_property(public TARGET ege-demo PROPERTY INTERFACE_COMPILE_OPTIONS)\n'
                cmake += 'if(public)\n message(FATAL_ERROR "Generated encoding must be private")\nendif()\n'
            else:
                cmake += 'assert_options(existing "/utf-8")\n'
            (root / 'CMakeLists.txt').write_text(cmake)
            result = subprocess.run(
                ['cmake', '-S', str(root), '-B', str(root / 'build'),
                 f'-DCMAKE_PROJECT_INCLUDE={root / "compiler-fixture.cmake"}'],
                text=True, capture_output=True, timeout=60)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_new_and_existing_projects_preserve_encoding_ownership(self):
        for fresh in (True, False):
            for prebuilt in (True, False):
                for msvc in (True, False):
                    with self.subTest(fresh=fresh, prebuilt=prebuilt, msvc=msvc):
                        self.configure(fresh=fresh, prebuilt=prebuilt, msvc=msvc)
