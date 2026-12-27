package net.rsprot.protocol.update

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NativeUpdateLibraryTest {
    @Test
    fun `select the JVM architecture even on a translated process`() {
        assertEquals("macos-x64", NativeUpdateLibrary.target("Mac OS X", "x86_64"))
        assertEquals("macos-arm64", NativeUpdateLibrary.target("Darwin", "aarch64"))
        assertEquals("windows-x64", NativeUpdateLibrary.target("Windows 11", "amd64"))
        assertEquals("linux-x64", NativeUpdateLibrary.target("Linux", "AMD64"))
        assertEquals("linux-arm64", NativeUpdateLibrary.target("Linux", "arm64"))
        assertNull(NativeUpdateLibrary.target("Windows 11", "arm64"))
        assertNull(NativeUpdateLibrary.target("Linux", "i386"))
        assertNull(NativeUpdateLibrary.target("FreeBSD", "amd64"))
    }
}
