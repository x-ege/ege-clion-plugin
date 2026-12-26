package org.xege.project

import java.io.File

/** CI loads EgeResourceCopier and resources from the delivered plugin JAR. */
object EgeNativeSmokeTool {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size in 1..3) { "Usage: EgeNativeSmokeTool <project-directory> [demo.cpp] [prebuilt]" }
        EgeResourceCopier { path -> EgeResourceCopier::class.java.getResourceAsStream("/assets/$path") }
            .generate(File(args[0]), args.getOrNull(1), prebuilt = args.getOrNull(2) == "prebuilt")
        println("Generated from packaged EgeResourceCopier: ${File(args[0]).canonicalPath}")
    }
}
