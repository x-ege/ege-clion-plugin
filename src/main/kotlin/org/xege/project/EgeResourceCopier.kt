package org.xege.project

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.NoSuchFileException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest

/** Stream-only access works identically from a plugin JAR and an unpacked classpath. */
class EgeResourceCopier internal constructor(
    private val open: (String) -> InputStream?,
    private val fileKey: (BasicFileAttributes) -> Any?
) {
    constructor(open: (String) -> InputStream?) : this(open, { it.fileKey() })

    companion object {
        private val projectLocks = ConcurrentHashMap<String, Any>()
    }
    private data class OwnedPath(val path: Path, val key: Any?, val checksum: String?)

    private fun trackTree(source: File, destination: File): List<OwnedPath> =
        source.walkTopDown().map { file ->
            val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            val path = destination.toPath().resolve(source.toPath().relativize(file.toPath()))
            OwnedPath(path, fileKey(attributes), if (attributes.isRegularFile) sha256(file.readBytes()) else null)
        }.toList()

    private fun rollback(paths: List<OwnedPath>, target: File): Set<String> {
        val remaining = sortedSetOf<String>()
        for (owned in paths.sortedByDescending { it.path.nameCount }) {
            try {
                val attributes = Files.readAttributes(owned.path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                // A renamed file keeps its identity. Windows JBR returns null for fileKey().
                // Never fall back to deleting by name or hash alone: a user's replacement can
                // have identical bytes. Preserve uncertain paths and report their location.
                if (owned.key == null || fileKey(attributes) != owned.key ||
                    (owned.checksum != null &&
                        (!attributes.isRegularFile || sha256(Files.readAllBytes(owned.path)) != owned.checksum))) {
                    remaining.add(target.toPath().relativize(owned.path).getName(0).toString())
                    continue
                }
                // Directory deletion only succeeds when empty, preserving new user files.
                Files.deleteIfExists(owned.path)
            } catch (_: NoSuchFileException) {
                // The path no longer exists.
            } catch (_: IOException) {
                remaining.add(target.toPath().relativize(owned.path).getName(0).toString())
            } catch (_: SecurityException) {
                remaining.add(target.toPath().relativize(owned.path).getName(0).toString())
            }
        }
        return remaining
    }

    private fun bytes(path: String): ByteArray =
        open(path)?.use { it.readBytes() } ?: throw IOException("Missing EGE resource: $path")

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private fun validateResourcePath(path: String) {
        require(!path.startsWith("/") && !path.contains('\\') && !path.contains(':') &&
            path.none { it == '\u0000' || it == '\r' || it == '\n' } &&
            path.split('/').none { it == ".." || it == "." || it.isEmpty() }) { "Unsafe resource path: $path" }
    }

    private fun verifiedBytes(index: Map<String, String>, path: String): ByteArray {
        val checksum = index[path] ?: throw IOException("Incomplete EGE bundle: $path")
        return bytes(path).also { require(sha256(it) == checksum) { "Corrupt EGE resource: $path" } }
    }

    private fun manifest(): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        bytes("resource-manifest.sha256").toString(Charsets.UTF_8).lineSequence()
            .filter { it.isNotBlank() }.forEach { line ->
                val parts = line.split("  ", limit = 2)
                require(parts.size == 2 && parts[0].matches(Regex("[a-f0-9]{64}"))) { "Invalid resource manifest" }
                val path = parts[1]
                validateResourcePath(path)
                require(entries.put(path, parts[0]) == null) { "Duplicate resource: $path" }
            }
        // This same checksum-bound list is used by the Python pack/ZIP verifier.
        val required = verifiedBytes(entries, "resource-required.txt").toString(Charsets.UTF_8)
            .split('\n').let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        require(required.isNotEmpty()) { "Empty required-resource list" }
        val seen = mutableSetOf<String>()
        for (path in required) {
            validateResourcePath(path)
            require(listOf("ege_src/", "ege_bundle/", "cmake_template/", "ege_demos/").any(path::startsWith)) {
                "Invalid required-resource path: $path"
            }
            require(seen.add(path)) { "Duplicate required-resource: $path" }
            require(entries.containsKey(path)) { "Incomplete EGE bundle: $path" }
        }
        return entries
    }

    fun generate(target: File, demo: String? = null, beforePublish: (() -> Unit)? = null,
                 prebuilt: Boolean = false, beforeInstall: (() -> Unit)? = null, progress: (String) -> Unit = {}) {
        val canonical = target.canonicalFile
        synchronized(projectLocks.computeIfAbsent(canonical.path) { Any() }) {
            generateLocked(canonical, demo, beforePublish, prebuilt, beforeInstall, progress)
        }
    }

    private fun generateLocked(target: File, demo: String?, beforePublish: (() -> Unit)?, prebuilt: Boolean, beforeInstall: (() -> Unit)?, progress: (String) -> Unit) {
        val index = manifest()
        val selectedDemo = if (demo == null) "cmake_template/main.cpp" else "ege_demos/$demo"
        require(index.containsKey(selectedDemo) && (demo == null ||
            (demo.endsWith(".cpp") && !demo.contains('/') && !demo.contains('\\')))) { "Unknown EGE demo: $demo" }
        require(!Files.exists(File(target, "ege").toPath(), NOFOLLOW_LINKS)) {
            "The ege directory already exists. Move it aside before installing the pinned native resources."
        }
        require(!target.exists() || target.isDirectory) { "Project path is not a directory: $target" }
        require(target.isDirectory || target.mkdirs()) { "Cannot create project directory: $target" }
        val cmake = File(target, "CMakeLists.txt")
        require(!Files.isSymbolicLink(cmake.toPath())) { "Refusing to replace a CMake symlink" }
        val originalCMake = if (cmake.exists()) cmake.readBytes() else null
        val stage = Files.createTempDirectory(target.toPath(), ".xege-stage-").toFile()
        val installed = mutableListOf<OwnedPath>()
        try {
            stageResources(stage, index, selectedDemo, prebuilt, progress)
            val content = cmakeContent(originalCMake, index)
            val stagedFiles = stage.listFiles().orEmpty().toList()
            checkDestinations(stagedFiles, target)
            // Stage CMake before the final cancellation check. No cancellable work after
            // the first destination move: this is the publication commit boundary.
            val stagedCMake = File(stage, "CMakeLists.txt")
            stagedCMake.writeText(content)
            beforeInstall?.invoke()
            installResources(stagedFiles, target, installed)
            beforePublish?.invoke()
            publishCMake(stagedCMake, cmake, originalCMake)
        } catch (error: Exception) {
            val remaining = rollback(installed, target)
            if (remaining.isNotEmpty()) {
                throw IOException(
                    "${error.message ?: "EGE generation failed"}. " +
                        "Some paths could not be safely rolled back in ${target.path}: ${remaining.joinToString(", ")}. " +
                        "Keep any user changes; inspect and move aside only generated files before retrying, " +
                        "or create an EGE project in a new empty directory. No uncertain path was deleted.", error)
            }
            throw error
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun stageResources(stage: File, index: Map<String, String>, selectedDemo: String, prebuilt: Boolean,
                               progress: (String) -> Unit) {
        val selected = index.filterKeys { (if (prebuilt) it.startsWith("ege_bundle/") else it.startsWith("ege_src/")) ||
            it.startsWith("cmake_template/") || it.startsWith("ege_demos/") }
        for (path in selected.keys) {
            progress(path)
            val data = verifiedBytes(index, path)
            val relative = when {
                path.startsWith("ege_bundle/") -> "ege/" + path.removePrefix("ege_bundle/")
                path.startsWith("ege_src/") -> "ege/" + path.removePrefix("ege_src/")
                path == selectedDemo -> "main.cpp"
                path == "cmake_template/gitignore.template" -> ".gitignore"
                path.startsWith("cmake_template/") && path != "cmake_template/main.cpp" &&
                    !path.removePrefix("cmake_template/").startsWith("CMakeLists_") -> path.removePrefix("cmake_template/")
                path.startsWith("ege_demos/") && !path.endsWith(".cpp") -> path.removePrefix("ege_demos/")
                else -> continue
            }
            val out = File(stage, relative)
            out.parentFile.mkdirs()
            out.writeBytes(data)
        }
    }

    private fun cmakeContent(originalCMake: ByteArray?, index: Map<String, String>): String {
        val includeLine = "include(\"\${CMAKE_CURRENT_LIST_DIR}/ege-project.cmake\")"
        return if (originalCMake != null) {
            val existing = originalCMake.toString(Charsets.UTF_8)
            require(!existing.contains("ege-project.cmake")) { "Project already has EGE integration" }
            existing + "\n# EGE native source integration\n" + includeLine + "\n"
        } else verifiedBytes(index, "cmake_template/CMakeLists_src.txt").toString(Charsets.UTF_8)
    }

    private fun preserveExisting(file: File): Boolean =
        file.name in setOf("main.cpp", ".gitignore", ".vscode") && Files.exists(file.toPath(), NOFOLLOW_LINKS)

    private fun checkDestinations(stagedFiles: List<File>, target: File) {
        // Check every destination before installing anything. Existing user sources are preserved.
        for (file in stagedFiles) {
            val dest = File(target, file.name)
            if (preserveExisting(dest)) continue
            require(!Files.exists(dest.toPath(), NOFOLLOW_LINKS)) { "Refusing to overwrite existing project file: $dest" }
        }
    }

    private fun installResources(stagedFiles: List<File>, target: File, installed: MutableList<OwnedPath>) {
        for (file in stagedFiles) {
            val dest = File(target, file.name)
            if (preserveExisting(dest)) continue
            val owned = trackTree(file, dest)
            Files.move(file.toPath(), dest.toPath())
            installed.addAll(owned)
        }
    }

    private fun publishCMake(stagedCMake: File, cmake: File, originalCMake: ByteArray?) {
        // Publish the entrypoint only after all resources have been installed.
        val currentCMake = if (Files.exists(cmake.toPath(), NOFOLLOW_LINKS)) {
            require(!Files.isSymbolicLink(cmake.toPath())) { "CMake changed during generation" }
            cmake.readBytes()
        } else null
        require(if (originalCMake == null) currentCMake == null else
            currentCMake != null && originalCMake.contentEquals(currentCMake)) { "CMake changed during generation; preserving user edits" }
        if (originalCMake == null) Files.move(stagedCMake.toPath(), cmake.toPath())
        else Files.move(stagedCMake.toPath(), cmake.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
}
