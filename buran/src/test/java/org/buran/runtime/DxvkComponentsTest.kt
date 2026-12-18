package org.buran.runtime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DxvkComponentsTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun installsBothArchitecturesAndFallsBackForAnOptionalLibrary() {
        val prefix = files.newFolder("prefix")
        val system32 = prefix.resolve("drive_c/windows/system32").apply { mkdirs() }
        val syswow64 = prefix.resolve("drive_c/windows/syswow64").apply { mkdirs() }
        val x64 = payload("x64", "d3d11.dll", "dxgi.dll", "d3d9.dll")
        val x86 = payload("x86", "d3d11.dll", "dxgi.dll")

        val prepared = DxvkComponents.prepareWow64(prefix, DxvkComponents.Installed(x64, x86))

        assertTrue(prepared.hasNativeDxvk)
        assertEquals("d3d11,dxgi=n;d3d9=n,b;d3d8,d3d10core=b", prepared.overrides)
        for ((target, payload) in listOf(system32 to x64, syswow64 to x86)) {
            for ((name, source) in payload) {
                assertEquals(source.readText(), target.resolve(name).readText())
            }
        }
    }

    @Test
    fun incompleteArchitectureUsesWineBuiltins() {
        val prefix = files.newFolder("prefix")
        val system32 = prefix.resolve("drive_c/windows/system32").apply { mkdirs() }
        val syswow64 = prefix.resolve("drive_c/windows/syswow64").apply { mkdirs() }
        val x64 = payload("x64", "d3d11.dll", "dxgi.dll")
        val x86 = payload("x86", "d3d11.dll")

        val prepared = DxvkComponents.prepareWow64(prefix, DxvkComponents.Installed(x64, x86))

        assertTrue(prepared.hasNativeDxvk)
        assertEquals("d3d11,dxgi=n,b;d3d8,d3d9,d3d10core=b", prepared.overrides)
        assertTrue(system32.resolve("d3d11.dll").isFile)
        assertFalse(syswow64.resolve("d3d11.dll").exists())
    }

    @Test
    fun staleNativeDllDisablesFallbackForTheCorePair() {
        val prefix = files.newFolder("prefix")
        val system32 = prefix.resolve("drive_c/windows/system32").apply { mkdirs() }
        val syswow64 = prefix.resolve("drive_c/windows/syswow64").apply { mkdirs() }
        syswow64.resolve("dxgi.dll").writeText("previous native DLL")
        val x64 = payload("x64", "d3d11.dll", "dxgi.dll")

        val prepared = DxvkComponents.prepareWow64(prefix, DxvkComponents.Installed(x64, emptyMap()))

        assertFalse(prepared.hasNativeDxvk)
        assertEquals("d3d8,d3d9,d3d10core,d3d11,dxgi=b", prepared.overrides)
        assertFalse(system32.resolve("d3d11.dll").exists())
        assertEquals("previous native DLL", syswow64.resolve("dxgi.dll").readText())
    }

    @Test
    fun onlyInstallsCompleteD3d12PairsWithDxgi() {
        val x64 = payload("x64", "d3d11.dll", "dxgi.dll", "d3d12.dll", "d3d12core.dll")
        val x86 = payload("x86", "d3d11.dll", "dxgi.dll", "d3d12.dll")
        val installed = DxvkComponents.Installed(x64, x86)
        assertEquals(x64, installed.files(64))
        assertEquals(setOf("d3d11.dll", "dxgi.dll"), installed.files(32).keys)
    }

    private fun payload(arch: String, vararg names: String): Map<String, File> {
        val directory = files.newFolder(arch)
        return names.associateWith { name -> directory.resolve(name).apply { writeText("$arch/$name") } }
    }
}
