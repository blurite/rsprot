package net.rsprot.protocol.update

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** The Kotlin backend never initializes this object or writes to the filesystem. */
internal object NativeUpdateLibrary {
    private const val LIBRARY = "rsprot_updates"

    internal fun target(
        osName: String,
        architecture: String,
    ): String? {
        val os = osName.lowercase(Locale.ROOT)
        val system =
            when {
                os.startsWith("windows") -> "windows"
                os.startsWith("mac") || os == "darwin" -> "macos"
                os == "linux" -> "linux"
                else -> return null
            }
        val arch =
            when (architecture.lowercase(Locale.ROOT)) {
                "x86_64", "amd64", "x64" -> "x64"
                "arm64", "aarch64" -> if (system == "windows") return null else "arm64"
                else -> return null
            }
        return "$system-$arch"
    }

    internal fun load(gpu: Boolean) {
        val filename = System.mapLibraryName(LIBRARY)
        val bundledOnly = java.lang.Boolean.getBoolean("net.rsprot.requireBundled")
        val override = System.getProperty("net.rsprot.nativeDirectory")
        if (override != null && !bundledOnly) {
            System.load(Path.of(override, filename).toAbsolutePath().toString())
            return
        }
        val target = target(System.getProperty("os.name"), System.getProperty("os.arch"))
        val base = "/META-INF/rsprot/$target/"
        if (target == null || javaClass.getResource(base + filename) == null) {
            check(!bundledOnly) { "RSProt has no bundled $filename for $target" }
            // Retain compatibility with a local build supplied via java.library.path.
            System.loadLibrary(LIBRARY)
            return
        }

        // Never reuse a predictable path in a shared temporary directory.
        val directory = Files.createTempDirectory("rsprot-").toAbsolutePath()
        directory.toFile().deleteOnExit()

        fun extract(name: String): Path {
            val path = directory.resolve(name)
            path.toFile().deleteOnExit()
            checkNotNull(javaClass.getResourceAsStream(base + name)) { "Missing native resource $base$name" }
                .use { Files.copy(it, path) }
            return path
        }

        if (gpu && target.startsWith("macos-")) extract("libMoltenVK.dylib")
        System.load(extract(filename).toString())
    }
}
