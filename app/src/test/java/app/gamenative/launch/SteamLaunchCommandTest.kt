package app.gamenative.launch

import com.winlator.core.ProcessHelper
import org.junit.Assert.*
import org.junit.Test

class SteamLaunchCommandTest {
    @Test fun pathsAndArgumentsSurviveBothLaunchers() {
        val launch = SteamLaunchCommand("My Game", "bin/Win64/\u0418\u0433\u0440\u0430.exe", "./data files/")
        val argv = listOf("", "player one", "D:\\My Saves\\", "a\"b", "\u0418\u0433\u0440\u0430")
        val encoded = WindowsCommandLine.format(argv)
        assertEquals(argv, SteamLaunchCommand.arguments(encoded))
        assertEquals(listOf(launch.exe) + argv, ProcessHelper.splitCommand(launch.command(encoded)).toList())
        assertEquals(launch.root + "\\data files", launch.directory)
        assertEquals("--workdir=" + launch.directory, launch.ubisoftArguments(argv).first())
    }

    @Test fun defaultDirectoryUsesExecutableParentAndExplicitDotUsesRoot() {
        assertEquals("bin\\x64", SteamLaunchCommand("game", "bin\\x64/game.exe").relativeDir)
        assertEquals("", SteamLaunchCommand("game", "bin/game.exe", ".").relativeDir)
        assertThrows(IllegalArgumentException::class.java) { SteamLaunchCommand("game", "game.exe", "../other") }
    }
}
