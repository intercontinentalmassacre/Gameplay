package org.buran.runtime

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WineFailureTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun errorLevelMessagesWithoutAFatalDiagnosticAreNotShown() {
        val log = temporary.newFile().apply {
            writeText(
                """
                0024:err:kerberos:kerberos_LsaApInitializePackage no Kerberos support, expect problems
                CProcessEnvironmentManager ERROR: preallocated environment variable missing, disabling
                0024:err:steamclient:steamclient_call CALLDIAG: SLOW call
                0024:err:steamclient:Steam_BGetCallback CBDIAG: Steam_BGetCallback callbackID=1222 cubParam=260
                wine: background diagnostics finished
                """.trimIndent(),
            )
        }
        assertEquals("Wine завершился с кодом 133.", wineFailure("Wine", 133, log))
    }

    @Test
    fun unhandledExceptionTakesPriorityOverLaterErrorLevelDiagnostics() {
        val log = temporary.newFile().apply {
            writeText(
                """
                wine: Unhandled exception: breakpoint
                0024:err:kerberos:kerberos_LsaApInitializePackage no Kerberos support
                0024:err:steamclient:Steam_BGetCallback CBDIAG: Steam_BGetCallback callbackID=1281 cubParam=272
                """.trimIndent(),
            )
        }
        assertEquals("Wine завершился с кодом 133.\nwine: Unhandled exception: breakpoint", wineFailure("Wine", 133, log))
    }

    @Test
    fun explicitFatalSignalIsShown() {
        val diagnostic = "Fatal signal 5 (SIGTRAP), code 1 (TRAP_BRKPT)"
        val log = temporary.newFile().apply { writeText(diagnostic) }
        assertEquals("Wine завершился с кодом 133.\n$diagnostic", wineFailure("Wine", 133, log))
    }

    @Test
    fun reportsGameAndPresentationCrashesEvenWithLaterWineNoise() {
        for (error in listOf(
            "wine: Unhandled page fault on read access to 00000000 at address 0C956A04",
            "016c:err:vulkan:vkQueuePresentKHR Exception 0xc0000005 in Unix call.",
        )) {
            val log = temporary.newFile().apply {
                writeText("$error\n" + "016c:err:sync:RtlLeaveCriticalSection\n".repeat(5000))
            }
            assertEquals("EXE завершился с кодом 3.\n$error", wineFailure("EXE", 3, log))
        }
    }

    @Test
    fun kernel32LoadFailureKeepsItsSpecificMessage() {
        val diagnostic = "wine: could not load kernel32.dll, status c0000135"
        val log = temporary.newFile().apply { writeText(diagnostic) }
        assertEquals(
            "Wine не смог загрузить системную библиотеку kernel32.dll.\nWine завершился с кодом 53.\n$diagnostic",
            wineFailure("Wine", 53, log),
        )
    }
}
