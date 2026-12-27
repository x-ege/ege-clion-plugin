package org.xege.project

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class CMakeProjectLinkerTest {
    class LegacyWorkspace {
        var linkedDirectory: File? = null
        fun linkCMakeProject(directory: File) {
            linkedDirectory = directory
        }
    }

    class CurrentWorkspace {
        var linkedDirectory: File? = null
        var legacyCalled = false
        fun linkCMakeProjectAsync(directory: File) {
            linkedDirectory = directory
        }
        fun linkCMakeProject(directory: File) {
            legacyCalled = true
        }
    }

    class BrokenWorkspace {
        val failure = IllegalStateException("CMake linking failed")
        var legacyCalled = false
        fun linkCMakeProjectAsync(directory: File) {
            throw failure
        }
        fun linkCMakeProject(directory: File) {
            legacyCalled = true
        }
    }

    @Test fun `legacy public link entry point remains compatible`() {
        val directory = File("project path")
        val workspace = LegacyWorkspace()
        linkGeneratedCMakeProject(workspace, directory)
        assertSame(directory, workspace.linkedDirectory)
    }

    @Test fun `whole directory is linked with current async entry point`() {
        val directory = File("project path")
        val workspace = CurrentWorkspace()
        linkGeneratedCMakeProject(workspace, directory)
        assertSame(directory, workspace.linkedDirectory)
        assertEquals(false, workspace.legacyCalled)
    }

    @Test fun `link failure propagates without calling the legacy method`() {
        val workspace = BrokenWorkspace()
        val error = assertFailsWith<IllegalStateException> {
            linkGeneratedCMakeProject(workspace, File("project path"))
        }
        assertSame(workspace.failure, error)
        assertEquals(false, workspace.legacyCalled)
    }

    @Test fun `missing API fails explicitly`() {
        assertFailsWith<NoSuchMethodException> {
            linkGeneratedCMakeProject(Any(), File("project path"))
        }
    }
}
