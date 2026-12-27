package org.xege.project

import com.intellij.openapi.progress.ProgressIndicator
import java.io.File

/** All platforms build the same pinned sources with the target platform's toolchain. */
internal fun requireSupportedPlatform(osName: String = System.getProperty("os.name")) {
    require(osName.startsWith("Windows") || osName.startsWith("Mac") ||
        osName.startsWith("Linux")) { "Unsupported EGE platform: $osName" }
}

object ResourceCopyHelper {
    fun generateProject(targetDir: File, demoFileName: String? = null, indicator: ProgressIndicator? = null, prebuilt: Boolean = false) {
        requireSupportedPlatform()
        EgeResourceCopier { path -> javaClass.getResourceAsStream("/assets/$path") }
            .generate(targetDir, demoFileName, prebuilt = prebuilt, beforeInstall = { indicator?.checkCanceled() }) { name ->
                indicator?.checkCanceled()
                indicator?.text2 = name
            }
    }
}
