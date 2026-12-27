package org.xege.project

import java.io.File
import java.lang.reflect.InvocationTargetException

/**
 * CLion 2023.3 exposes linkCMakeProject(File), while current CLion
 * exposes linkCMakeProjectAsync(File) alongside a suspend overload.
 * Both are public entry points. Select a real method by its exact public
 * signature rather than linking a removed JVM descriptor or invoking a
 * compiler-generated coroutine method.
 *
 * The caller must be on the write-safe EDT, after the generated files have
 * been refreshed. Only absence of the newer method permits fallback.
 */
internal fun linkGeneratedCMakeProject(workspace: Any, directory: File) {
    val type = workspace.javaClass
    val link = try {
        type.getMethod("linkCMakeProjectAsync", File::class.java)
    } catch (_: NoSuchMethodException) {
        type.getMethod("linkCMakeProject", File::class.java)
    }
    check(link.returnType == Void.TYPE) {
        "Unsupported CLion CMake project linking signature: $link"
    }
    try {
        link.invoke(workspace, directory)
    } catch (e: InvocationTargetException) {
        // Surface the underlying IDE error; never silently fall back after
        // a failed operation, which might already have changed model state.
        throw e.targetException
    }
}
