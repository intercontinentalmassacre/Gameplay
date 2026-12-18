package org.buran.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BionicSteamRuntimeTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun wrapperLoaderUsesOnlyTheSelectedPrivatePackage() {
        val root = files.root.canonicalFile
        val image = root.resolve("imagefs")
        val selected = root.resolve("buran/vulkan-wrappers/wrapper-apk-123")
        fun lookup(icd: String) = TurnipDrivers.wrapperLibraryPath(image, mapOf("VK_DRIVER_FILES" to icd))

        assertEquals(selected.path, lookup(selected.resolve("wrapper_icd.aarch64.json").path))
        assertEquals(null, lookup(selected.resolve("freedreno_icd.aarch64.json").path))
        assertEquals(null, lookup(image.resolve("usr/share/vulkan/icd.d/wrapper_icd.aarch64.json").path))
        assertEquals(null, lookup(root.resolve("other/wrapper_icd.aarch64.json").path))
    }

    @Test
    fun softwarePresentationDisablesWrapperWaitOnlyWhenUnspecified() {
        val display = mapOf("MESA_VK_WSI_DEBUG" to "sw")
        val wrapper = mapOf("VK_DRIVER_FILES" to "/test/wrapper_icd.aarch64.json")
        val flag = "WRAPPER_DISABLE_PRESENT_WAIT"
        val fallback = BionicSteamRuntime.displayOverrides(display, wrapper)
        assertEquals("1", fallback[flag])
        assertEquals("1", fallback["NO_PRESENT_WAIT"])
        assertEquals(display, BionicSteamRuntime.displayOverrides(display, wrapper + (flag to "0")))
        assertEquals(display, BionicSteamRuntime.displayOverrides(display, mapOf("VK_DRIVER_FILES" to "/freedreno.json")))
        assertTrue(BionicSteamRuntime.displayOverrides(emptyMap(), wrapper).isEmpty())
    }

    @Test
    fun linearPresentationOnlyForTurnipWithSoftwareX11AndNoExplicitBufferPreference() {
        val key = "MESA_VK_WSI_DEBUG"
        val display = mapOf(key to "sw")
        val driver = mapOf("VK_DRIVER_FILES" to "/test/wrapper_icd.aarch64.json",
            "ADRENOTOOLS_DRIVER_NAME" to "vulkan.ad07xx.so")
        assertEquals("sw,linear", BionicSteamRuntime.displayOverrides(display, driver)[key])
        assertEquals("buffer,sw", BionicSteamRuntime.displayOverrides(display, driver + (key to "buffer"))[key])
        assertTrue(BionicSteamRuntime.displayOverrides(emptyMap(), driver).isEmpty())
    }

    @Test
    fun displayRetainsWrapperSyncWhenXwaylandNeedsSoftwarePresentation() {
        val key = "MESA_VK_WSI_DEBUG"
        val result = BionicSteamRuntime.displayOverrides(
            mapOf(key to "sw", "WINE_DISABLE_VULKAN_OPWR" to "0", "LD_PRELOAD" to "/ignored"),
            mapOf(key to "forcesync,sw"),
        )
        assertEquals(mapOf(key to "forcesync,sw", "WINE_DISABLE_VULKAN_OPWR" to "0"), result)
    }

    @Test
    fun legacyDxvkGetsAPersistentStateCacheOutsideTheGameDirectory() {
        val id = "b".repeat(32)
        val version = "1.11.1-sarek-pocket-d3d9-1"
        val dir = files.root.canonicalFile.resolve("shader-cache/$id/dxvk/$version/32")
        val env = BionicShaderCaches.dxvkStateCache(files.root, id, version, 32)
        assertTrue(dir.isDirectory)
        assertEquals("Z:" + dir.path.replace('/', '\\'), env["DXVK_STATE_CACHE_PATH"])
        assertEquals(env, BionicShaderCaches.dxvkStateCache(files.root, id, version, 32))
        assertTrue(BionicShaderCaches.dxvkStateCache(files.root, id, "2.7.1", 32).isEmpty())
    }

    @Test
    fun redirectIsAppendedWithoutLosingConfiguredPreloads() {
        assertEquals(
            "/guest/libandroid-sysvshm.so:/guest/extra.so:/guest/libredirect-bionic-wx.so",
            BionicSteamRuntime.guestPreloads(
                "/guest/libandroid-sysvshm.so /guest/extra.so:/guest/libandroid-sysvshm.so",
                "/guest/libredirect-bionic-wx.so",
            ),
        )
    }

    @Test
    fun duplicateRedirectAndMissingPreloadsAreHandled() {
        val redirect = "/guest/libredirect-bionic.so"
        assertEquals(redirect, BionicSteamRuntime.guestPreloads(redirect, redirect))
        assertEquals(redirect, BionicSteamRuntime.guestPreloads(null, redirect))
        assertEquals("", BionicSteamRuntime.guestPreloads(null, null))
    }

    @Test
    fun androidRelocationRunsBeforeTheWineWxPreload() {
        val wx = "/guest/libredirect-bionic-wx.so"
        val relocation = "/guest/libburan_redirect_bionic.so"
        val sysv = "/guest/libandroid-sysvshm.so"
        assertEquals("$sysv:$relocation:$wx", BionicSteamRuntime.guestPreloads("$wx:$sysv:$relocation", wx, relocation))
    }

    @Test
    fun rendererInterposerIsFirstAndOnlyAddedToTheGamePreload() {
        val renderer = "/guest/libburan_dri3bridge.so"
        val relocation = "/guest/libburan_redirect_bionic.so"
        val sysv = "/guest/libandroid-sysvshm.so"
        assertEquals("$renderer:$sysv:$relocation",
            BionicSteamRuntime.guestPreloads("$sysv:$renderer", null, relocation, renderer))
        assertEquals("$sysv:$relocation", BionicSteamRuntime.guestPreloads(sysv, null, relocation))
    }
}
