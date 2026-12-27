package org.xege.project

import java.io.File
import java.nio.file.Files
import kotlin.test.*

class EgeNativeResourcesTest {
    private fun resource(path: String) = javaClass.getResourceAsStream("/assets/$path")
    private fun copier() = EgeResourceCopier(::resource)
    private fun project(test: (File) -> Unit) {
        val dir = Files.createTempDirectory("ege-resources-").toFile()
        try { test(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun `supported platform validation is explicit`() {
        for (os in listOf("Windows 11", "Mac OS X", "Linux")) requireSupportedPlatform(os)
        assertFailsWith<IllegalArgumentException> { requireSupportedPlatform("DarwinUnknown") }
    }

    @Test fun `generation includes native backends camera helpers images and licenses`() = project { dir ->
        copier().generate(dir, "camera_base.cpp")
        for (name in listOf("ege/cmake/EgeSources.cmake", "ege/src/backend/macos/MacWindow.mm",
            "ege/src/backend/linux/LinuxWindow.cpp", "ege/3rdparty/ccap/src/ccap_imp_apple.mm",
            "ege/3rdparty/ccap/LICENSE", "ege/LICENSE", "ege/THIRD_PARTY_NOTICES.md",
            "ege/licenses/AGPL-3.0.txt", "ege/licenses/ccap-MIT.txt",
            "ege/licenses/stb-MIT-or-public-domain.txt", "ege/licenses/sdefl-sinfl-MIT-or-public-domain.txt",
            "camera_demo_screen.h", "getimage.png",
            "getimage.jpg", "macos-camera-info.plist", "ege-project.cmake", ".gitignore", ".vscode/settings.json")) assertTrue(File(dir, name).isFile, name)
        assertTrue(File(dir, "main.cpp").readText().contains("camera_demo_screen.h"))
        val settings = File(dir, ".vscode/settings.json").readText()
        assertFalse(settings.contains("CMAKE_SYSTEM_NAME"))
        assertFalse(settings.contains("mingw"))
        assertFalse(dir.walkTopDown().any { it.extension in listOf("a", "lib", "dll", "exe") })
    }

    @Test fun `prebuilt generation imports exact SDK without source`() = project { dir ->
        copier().generate(dir, "graph_5star.cpp", prebuilt = true)
        assertTrue(File(dir, "ege/lib/linux/x86_64/libgraphics.a").isFile)
        assertTrue(File(dir, "ege/lib/macOS/libgraphics.a").isFile)
        assertTrue(File(dir, "ege/lib/msvc/x64/graphicsd.lib").isFile)
        assertTrue(File(dir, "ege/lib/mingw64/libgraphics.a").isFile)
        assertFalse(File(dir, "ege/src").exists())
        assertTrue(File(dir, "ege/cmake/EgeSDK.cmake").isFile)
    }

    @Test fun `conversion preserves existing sources and appends CMake integration`() = project { dir ->
        val cmake = "cmake_minimum_required(VERSION 3.13)\nproject(existing)\nadd_executable(app main.cpp)\n"
        File(dir, "CMakeLists.txt").writeText(cmake)
        File(dir, "main.cpp").writeText("// user source")
        File(dir, ".gitignore").writeText("user-ignore")
        File(dir, ".vscode").mkdir()
        File(dir, ".vscode/settings.json").writeText("user-settings")
        copier().generate(dir)
        assertEquals("// user source", File(dir, "main.cpp").readText())
        assertEquals("user-ignore", File(dir, ".gitignore").readText())
        assertEquals("user-settings", File(dir, ".vscode/settings.json").readText())
        assertTrue(File(dir, "CMakeLists.txt").readText().startsWith(cmake))
        assertTrue(File(dir, "CMakeLists.txt").readText().contains("include(\"\${CMAKE_CURRENT_LIST_DIR}/ege-project.cmake\")"))
    }

    @Test fun `corrupt and missing resources fail before publishing CMake`() = project { dir ->
        for (missing in listOf(true, false)) {
            val broken = EgeResourceCopier { path ->
                if (path == "ege_src/src/backend/macos/MacWindow.mm") {
                    if (missing) null else "corrupted".byteInputStream()
                } else resource(path)
            }
            assertFails { broken.generate(dir) }
            assertFalse(File(dir, "CMakeLists.txt").exists())
            assertFalse(File(dir, "ege").exists())
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun `required resource authority is checksummed and missing manifest entries fail closed`() = project { dir ->
        val altered = EgeResourceCopier { path ->
            if (path == "resource-required.txt") "ege_src/LICENSE\n".byteInputStream() else resource(path)
        }
        assertFailsWith<IllegalArgumentException> { altered.generate(dir) }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        val absent = EgeResourceCopier { path ->
            if (path == "resource-manifest.sha256") {
                resource(path)!!.bufferedReader().use { reader ->
                    reader.readLines().filterNot { it.endsWith("  ege_src/licenses/ccap-MIT.txt") }.joinToString("\n").byteInputStream()
                }
            } else resource(path)
        }
        assertFailsWith<IllegalArgumentException> { absent.generate(dir) }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun `unknown demo and existing EGE directory are not overwritten`() = project { dir ->
        assertFails { copier().generate(dir, "../escape.cpp") }
        File(dir, "ege").mkdir()
        File(dir, "ege/user.txt").writeText("keep")
        assertFails { copier().generate(dir) }
        assertEquals("keep", File(dir, "ege/user.txt").readText())
    }

    @Test fun `rollback preserves concurrent user files edits and CMake`() = project { dir ->
        File(dir, "CMakeLists.txt").writeText("# original CMake\n")
        assertFails {
            copier().generate(dir, beforePublish = {
                File(dir, "ege/user.txt").writeText("new user file")
                File(dir, "ege/LICENSE").writeText("user edit")
                File(dir, "getimage.png").delete()
                File(dir, "getimage.png").writeText("user replacement")
                File(dir, "CMakeLists.txt").writeText("# concurrent user edit\n")
            })
        }
        assertEquals("new user file", File(dir, "ege/user.txt").readText())
        assertEquals("user edit", File(dir, "ege/LICENSE").readText())
        assertEquals("user replacement", File(dir, "getimage.png").readText())
        assertEquals("# concurrent user edit\n", File(dir, "CMakeLists.txt").readText())
        assertFalse(File(dir, "ege-project.cmake").exists())
        assertFalse(dir.listFiles().orEmpty().any { it.name.startsWith(".xege-stage-") })
    }

    @Test fun `failed final publication removes only unchanged generated files`() = project { dir ->
        assertFails { copier().generate(dir, beforePublish = { error("publication failed") }) }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun `no file identity preserves all uncertain paths and explains recovery`() = project { dir ->
        val original = "# user CMake\n"
        File(dir, "CMakeLists.txt").writeText(original)
        File(dir, "main.cpp").writeText("// user source")
        val error = assertFailsWith<java.io.IOException> {
            EgeResourceCopier(::resource) { null }.generate(dir, beforePublish = {
                File(dir, "ege/user.txt").writeText("new concurrent file")
                File(dir, "ege/LICENSE").writeText("edited generated file")
                File(dir, "getimage.png").delete()
                File(dir, "getimage.png").writeText("replacement")
                File(dir, "CMakeLists.txt").writeText("# concurrent user CMake\n")
                error("publication failed")
            })
        }
        assertTrue(error.message!!.contains("could not be safely rolled back"))
        assertTrue(error.message!!.contains("ege"))
        assertTrue(error.message!!.contains("getimage.png"))
        assertTrue(error.message!!.contains("new empty directory"))
        assertEquals("// user source", File(dir, "main.cpp").readText())
        assertEquals("# concurrent user CMake\n", File(dir, "CMakeLists.txt").readText())
        assertEquals("new concurrent file", File(dir, "ege/user.txt").readText())
        assertEquals("edited generated file", File(dir, "ege/LICENSE").readText())
        assertEquals("replacement", File(dir, "getimage.png").readText())
        assertFalse(dir.listFiles().orEmpty().any { it.name.startsWith(".xege-stage-") })
    }

    @Test fun `last cancellation checkpoint leaves existing project untouched even without file identity`() = project { dir ->
        val cmake = "# original CMake\n"
        File(dir, "CMakeLists.txt").writeText(cmake)
        File(dir, "main.cpp").writeText("// user source")
        val cancelled = java.util.concurrent.CancellationException("cancel before publication")
        val result = assertFailsWith<java.util.concurrent.CancellationException> {
            EgeResourceCopier(::resource) { null }.generate(dir, beforeInstall = {
                // This is the last cancellable step; no destination file has moved.
                assertEquals(setOf("CMakeLists.txt", "main.cpp"),
                    dir.listFiles().orEmpty().map { it.name }.filterNot { it.startsWith(".xege-stage-") }.toSet())
                throw cancelled
            })
        }
        assertSame(cancelled, result)
        assertEquals(cmake, File(dir, "CMakeLists.txt").readText())
        assertEquals("// user source", File(dir, "main.cpp").readText())
        assertEquals(setOf("CMakeLists.txt", "main.cpp"), dir.listFiles().orEmpty().map { it.name }.toSet())
    }

    @Test fun `JAR resources work without directory entries`() = project { dir ->
        val jar = File(dir, "resources.jar")
        java.util.jar.JarOutputStream(jar.outputStream()).use { output ->
            val index = resource("resource-manifest.sha256")!!.use { it.readBytes() }
            val paths = index.toString(Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }
                .map { it.substringAfter("  ") }.toList() + "resource-manifest.sha256"
            for (path in paths) {
                output.putNextEntry(java.util.jar.JarEntry("assets/$path"))
                resource(path)!!.use { it.copyTo(output) }
                output.closeEntry()
            }
        }
        java.net.URLClassLoader(arrayOf(jar.toURI().toURL()), null).use { loader ->
            EgeResourceCopier { path -> loader.getResourceAsStream("assets/$path") }
                .generate(File(dir, "generated"), "graph_getimage.cpp")
        }
        assertTrue(File(dir, "generated/getimage.png").isFile)
        assertTrue(File(dir, "generated/main.cpp").readText().contains("getimage.png"))
    }

    @Test fun `generate project for native build verification`() {
        val dir = File("build/native-smoke-project")
        dir.deleteRecursively()
        copier().generate(dir)
    }
}
