package com.isycat.ditto3d.renderer

import java.lang.foreign.Arena
import java.lang.foreign.SymbolLookup
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.listDirectoryEntries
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

    val isAvailable: Boolean get() = name != null

    val symbols: SymbolLookup by lazy {
        val name = checkNotNull(name) { "There is no WebGPU library for this computer" }
        val resource = checkNotNull(javaClass.getResourceAsStream("wgpu/$name")) { "$name is missing from the ditto3d-renderer jar" }
        val library = resource.use { it.readBytes() }
        if (isWindows) loadKept(library) else loadUnlinked(library)
    }

    /** Linux and macOS keep a loaded library without its file, so nothing stays behind. */
    private fun loadUnlinked(library: ByteArray): SymbolLookup {
        val file = createTempFile("ditto3d-renderer")
        try {
            file.writeBytes(library)
            return load(file)
        } finally {
            file.deleteIfExists()
        }
    }

    /** Windows cannot delete a loaded library, so one file stays for every later start, and those of other versions go. */
    private fun loadKept(library: ByteArray): SymbolLookup {
        val file = Path.of(System.getProperty("java.io.tmpdir"), "$KEPT${CRC32().apply { update(library) }.value.toString(16)}.dll")
        if (!Files.exists(file) || !Files.readAllBytes(file).contentEquals(library)) {
            val unpacked = createTempFile(file.parent, "ditto3d-renderer")
            unpacked.writeBytes(library)
            Files.move(unpacked, file, StandardCopyOption.REPLACE_EXISTING)
        }
        for (other in file.parent.listDirectoryEntries("$KEPT*.dll")) {
            if (other != file) runCatching { other.deleteIfExists() } // Another program may be using it.
        }
        return load(file)
    }

    private fun load(file: Path): SymbolLookup = SymbolLookup.libraryLookup(file, Arena.global())

    private const val KEPT = "ditto3d-renderer-wgpu-"
}
