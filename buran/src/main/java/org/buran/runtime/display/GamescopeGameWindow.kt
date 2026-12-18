package org.buran.runtime.display

import android.graphics.RectF
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.math.min

internal class GamescopeGameWindow private constructor(
    private val x11: X11Requests,
    private val identity: GameWindowIdentity,
    private val desktop: Boolean,
) : AutoCloseable {
    private val root = x11.root
    private var lastFocus = ""
    private val focusAtom = x11.internAtom("GAMESCOPE_FOCUSED_WINDOW")
    private val typeAtom = x11.internAtom("_NET_WM_WINDOW_TYPE")
    private val pidAtom = x11.internAtom("_NET_WM_PID")
    private val normalAtom = x11.internAtom("_NET_WM_WINDOW_TYPE_NORMAL")

    data class Content(val source: RectF, val width: Int, val height: Int)

    fun isReady(): Boolean = findWindow(logFocus = true) != null

    fun content(): Content? {
        val (window, desktopWindow) = findWindow(logFocus = true) ?: return null
        val (width, height) = size(window) ?: return null
        val (baseWidth, baseHeight) = if (desktopWindow == null) width to height
            else size(desktopWindow) ?: return null
        val visible = if (desktopWindow == null) {
            RectF(0f, 0f, width.toFloat(), height.toFloat())
        } else {
            val position = x11.request(40, 16) { // TranslateCoordinates
                putInt(window).putInt(desktopWindow).putShort(0).putShort(0)
            } ?: return null
            if (position.get(1).toInt() == 0) return null
            val left = position.getShort(12).toFloat()
            val top = position.getShort(14).toFloat()
            RectF(left, top, left + width, top + height)
        }
        if (!visible.intersect(0f, 0f, baseWidth.toFloat(), baseHeight.toFloat())) return null
        // Gamescope centers the focused desktop or game window in its output.
        val scale = min(OUTPUT_WIDTH / baseWidth, OUTPUT_HEIGHT / baseHeight)
        val offsetX = (OUTPUT_WIDTH - baseWidth * scale) / 2
        val offsetY = (OUTPUT_HEIGHT - baseHeight * scale) / 2
        return Content(
            RectF(
                (offsetX + visible.left * scale) / OUTPUT_WIDTH,
                (offsetY + visible.top * scale) / OUTPUT_HEIGHT,
                (offsetX + visible.right * scale) / OUTPUT_WIDTH,
                (offsetY + visible.bottom * scale) / OUTPUT_HEIGHT,
            ),
            visible.width().toInt(), visible.height().toInt(),
        )
    }

    private fun findWindow(logFocus: Boolean = false): Pair<Int, Int?>? {
        // Gamescope selects this global focus only after the window has a completed buffer commit.
        val focus = x11.property(root, focusAtom, 6)?.takeIf { it.get(1).toInt() == 32 && it.getInt(16) == 1 }
            ?.getInt(32) ?: 0
        val classes = if (focus == 0 || focus == root) emptyList() else windowClasses(focus)
        val description = "focus=0x${focus.toUInt().toString(16)} class=${classes.joinToString("/")}"
        if (logFocus && description != lastFocus) {
            Log.i("BuranWindow", description)
            lastFocus = description
        }
        if (matches(focus, classes) && isMainWindow(focus)) return focus to null
        if (!desktop || classes.none { it.equals("explorer.exe", ignoreCase = true) }) return null

        // Wine uses the explorer window as the virtual root for its application windows.
        return children(focus).lastOrNull { child ->
            matches(child, windowClasses(child)) && isMainWindow(child)
        }?.let { it to focus }
    }

    private fun matches(window: Int, classes: List<String>): Boolean = identity.matches(classes) workingDirectory@{
        val pid = x11.property(window, pidAtom, 6) // CARDINAL
            ?.takeIf { it.get(1).toInt() == 32 && it.getInt(8) == 6 && it.getInt(16) == 1 }
            ?.getInt(32)?.takeIf { it > 0 } ?: return@workingDirectory null
        try {
            Files.readSymbolicLink(File("/proc/$pid/cwd").toPath()).takeIf { it.isAbsolute }?.toFile()
        } catch (_: IOException) {
            null // The window's process may have exited or its cwd may be inaccessible.
        }
    }

    fun presentWindows(): Set<Int> {
        val window = findWindow()?.first ?: return emptySet()
        val windows = linkedSetOf(window)
        val pending = ArrayDeque<Int>().apply { add(window) }
        while (pending.isNotEmpty() && windows.size < 64) {
            children(pending.removeFirst()).take(64 - windows.size).forEach {
                if (windows.add(it)) pending.add(it)
            }
        }
        return windows
    }

    private fun isMainWindow(window: Int): Boolean {
        val attributes = x11.request(3, 8) { putInt(window) } ?: return false // GetWindowAttributes
        if (attributes.getShort(12).toInt() != 1 || attributes.get(26).toInt() != 2) return false
        val type = x11.property(window, typeAtom, 4) // ATOM
        if (type != null && type.getInt(8) != 0 &&
            (type.get(1).toInt() != 32 || type.getInt(16) == 0 || type.getInt(32) != normalAtom)
        ) return false
        val transient = x11.property(window, 68, 33) // WM_TRANSIENT_FOR, WINDOW
        if (transient == null || transient.getInt(8) != 0) return false
        return size(window) != null
    }

    private fun size(window: Int): Pair<Int, Int>? {
        val geometry = x11.request(14, 8) { putInt(window) } ?: return null // GetGeometry
        val width = geometry.getShort(16).toInt() and 0xffff
        val height = geometry.getShort(18).toInt() and 0xffff
        return if (width > 1 && height > 1) width to height else null
    }

    private fun windowClasses(window: Int): List<String> {
        val reply = x11.property(window, 67, 31) ?: return emptyList() // WM_CLASS, STRING
        if (reply.get(1).toInt() != 8 || reply.getInt(8) != 31) return emptyList()
        return String(reply.array(), 32, reply.getInt(16), Charsets.UTF_8).split('\u0000', limit = 3).take(2)
    }

    private fun children(window: Int): IntArray {
        val reply = x11.request(15, 8) { putInt(window) } ?: return intArrayOf() // QueryTree
        return IntArray(reply.getShort(16).toInt() and 0xffff) { reply.getInt(32 + it * 4) }
    }

    override fun close() = x11.close()

    companion object {
        private const val OUTPUT_WIDTH = 1280f
        private const val OUTPUT_HEIGHT = 720f

        fun open(path: File, cookie: ByteArray, identity: GameWindowIdentity, desktop: Boolean): GamescopeGameWindow {
            val x11 = X11Requests.open(path, cookie)
            return try {
                GamescopeGameWindow(x11, identity, desktop)
            } catch (error: Exception) {
                x11.close()
                throw error
            }
        }
    }
}
