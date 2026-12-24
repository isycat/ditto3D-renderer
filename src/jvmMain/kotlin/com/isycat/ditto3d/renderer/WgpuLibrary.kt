package com.isycat.ditto3d.renderer

import java.io.IOException
import java.lang.foreign.Arena
import java.lang.foreign.SymbolLookup
import java.nio.file.Path
import java.util.zip.CRC32
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

/** The wgpu-native inside this jar. A library can only be loaded from a file of its own, so it is unpacked first. */
internal object WgpuLibrary {
    private val system = System.getProperty("os.name").lowercase()
    private val isWindows = system.startsWith("windows")

    /** Null on a computer this jar has no library for. */
    private val name: String? = when (System.getProperty("os.arch").lowercase()) {
        "amd64", "x86_64" -> when {
            isWindows -> "windows-x64/wgpu_native.dll"
            system.startsWith("linux") -> "linux-x64/libwgpu_native.so"
            else -> null
        }

        "aarch64" -> if (system.startsWith("mac")) "macos-arm64/libwgpu_native.dylib" else null

        else -> null
    }

    /** The library an app ships itself, which is loaded from where it is. */
    private val shipped: String? = System.getProperty("ditto3d.renderer.library")

    /** Where an app wants the library unpacked. */
    private val chosen: Path? = System.getProperty("ditto3d.renderer.directory")?.let(Path::of)

    val isAvailable: Boolean get() = shipped != null || name != null

    val symbols: SymbolLookup by lazy {
        when {
            shipped != null -> load(Path.of(shipped).toAbsolutePath())
            isWindows -> load(keep(unpack(), chosen ?: Path.of(System.getProperty("user.home"), ".ditto3d-renderer")))
            else -> loadUnlinked(unpack())
        }
    }

    private fun unpack(): ByteArray {
        val name = checkNotNull(name) { "There is no WebGPU library for this computer" }
        val resource = checkNotNull(javaClass.getResourceAsStream("wgpu/$name")) { "$name is missing from the ditto3d-renderer jar" }
        return resource.use { it.readBytes() }
    }

    /** Linux and macOS keep a loaded library without its file, so nothing stays behind. */
    private fun loadUnlinked(library: ByteArray): SymbolLookup {
        val file = createTempFile(chosen?.createDirectories(), "ditto3d-renderer")
        try {
            file.writeBytes(library)
            return load(file)
        } finally {
            file.deleteIfExists()
        }
    }

    /**
     * Windows cannot delete a loaded library. So [directory] keeps one file, which every later start uses again, and those
     * of other versions go.
     */
    internal fun keep(library: ByteArray, directory: Path): Path {
        directory.createDirectories()
        val file = directory.resolve("$KEPT${CRC32().apply { update(library) }.value.toString(16)}.dll").toAbsolutePath()
        if (!file.holds(library)) {
            val unpacked = createTempFile(directory, "unpacking")
            try {
                unpacked.writeBytes(library)
                unpacked.moveTo(file, overwrite = true)
            } catch (e: IOException) {
                // Another program that started at the same time may have been first, and its file cannot be replaced.
                if (!file.holds(library)) throw e
            } finally {
                unpacked.deleteIfExists()
            }
        }
        for (other in directory.listDirectoryEntries("$KEPT*.dll")) {
            if (other.name != file.name) runCatching { other.deleteIfExists() } // Another program may be using it.
        }
        return file
    }

    private fun Path.holds(library: ByteArray) = exists() && readBytes().contentEquals(library)

    private fun load(file: Path): SymbolLookup = SymbolLookup.libraryLookup(file, Arena.global())

    private const val KEPT = "ditto3d-renderer-wgpu-"
}
