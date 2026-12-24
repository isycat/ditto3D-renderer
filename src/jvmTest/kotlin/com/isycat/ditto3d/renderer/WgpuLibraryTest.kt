package com.isycat.ditto3d.renderer

import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class WgpuLibraryTest {
    @Test
    fun aKeptLibraryIsUsedAgain() = withDirectory { directory ->
        val first = WgpuLibrary.keep(byteArrayOf(1, 2, 3), directory)
        val written = first.getLastModifiedTime()
        assertEquals(first, WgpuLibrary.keep(byteArrayOf(1, 2, 3), directory))
        assertEquals(written, first.getLastModifiedTime())
        assertEquals(1, directory.listDirectoryEntries().size)
    }

    @Test
    fun anotherVersionReplacesTheKeptLibrary() = withDirectory { directory ->
        WgpuLibrary.keep(byteArrayOf(1, 2, 3), directory)
        val second = WgpuLibrary.keep(byteArrayOf(4, 5), directory)
        assertContentEquals(byteArrayOf(4, 5), second.readBytes())
        assertEquals(1, directory.listDirectoryEntries().size)
    }

    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    private fun withDirectory(test: (Path) -> Unit) {
        val directory = createTempDirectory("ditto3d-renderer-test")
        try {
            test(directory.resolve("new"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
