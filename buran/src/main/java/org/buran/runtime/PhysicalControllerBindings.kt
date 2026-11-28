package org.buran.runtime

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.droiddeck.launcher.wayland.WaylandCompositor as Compositor
import kotlin.math.roundToInt

internal const val GAMEPLAY_PHYSICAL_CONTROLLER = "buran.physicalController"

/** Combines physical sources before emitting virtual buttons, keys and pointer events. */
internal class PhysicalControllerBindings(
    private val openMenu: () -> Unit,
    private val showKeyboard: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var profile: Bundle? = null
    private var sources: Bundle? = null
    private var cursorSpeed = 1f
    private val digital = mutableMapOf<Int, Float>()
    private val analog = mutableMapOf<Int, Float>()
    private var active = emptyMap<String, Float>()
    private var heldKeys = emptySet<Int>()
    private var lastScroll = 0L
    val mapped get() = sources != null
    fun hasSource(keyCode: Int) = sources?.containsKey(keyCode.toString()) == true
    var padConnected = true
        private set

    private val repeat = object : Runnable {
        override fun run() {
            val dx = strength("MOUSE_MOVE_RIGHT") - strength("MOUSE_MOVE_LEFT")
            val dy = strength("MOUSE_MOVE_DOWN") - strength("MOUSE_MOVE_UP")
            if (dx * dx + dy * dy >= 0.08f * 0.08f) {
                val scale = 10f * 256 * cursorSpeed
                Compositor.nativeSendSceneInput(6, (dx * scale).roundToInt(), (dy * scale).roundToInt())
            }
            val now = SystemClock.uptimeMillis()
            if (now - lastScroll >= 90) scroll(now)
            if (hasRepeats()) handler.postDelayed(this, 16)
        }
    }

    fun configure(settings: Bundle?, descriptor: String?) {
        profile = settings
        cursorSpeed = settings?.getFloat("cursorSpeed", 1f)?.takeIf(Float::isFinite) ?: 1f
        select(descriptor)
    }

    fun select(descriptor: String?) {
        clear()
        sources = descriptor?.let { profile?.getBundle(it) } ?: profile?.getBundle("*")
        padConnected = sources?.let { bindings ->
            bindings.keySet().any { bindings.getString(it)?.startsWith("GAMEPAD_") == true }
        } ?: true
    }

    fun key(code: Int, pressed: Boolean) {
        if (pressed) digital[code] = 1f else digital.remove(code)
        update()
    }

    fun motion(codes: IntArray, values: FloatArray) {
        analog.clear()
        for (i in codes.indices) {
            if (values[i] > 0f) analog[codes[i]] = values[i]
        }
        update()
    }

    fun clear() {
        digital.clear()
        analog.clear()
        update()
    }

    private fun update() {
        val previous = active
        val next = mutableMapOf<String, Float>()
        for (input in listOf(digital, analog)) {
            for ((source, strength) in input) {
                val target = sources?.getString(source.toString()) ?: continue
                next[target] = maxOf(next[target] ?: 0f, strength)
            }
        }
        active = next
        val keys = next.keys.flatMap(::keyCodes).toSet()
        for (code in (heldKeys - keys).toList().asReversed()) Compositor.nativeSendKey(code, 0)
        for (code in keys - heldKeys) Compositor.nativeSendKey(code, 1)
        heldKeys = keys
        for ((name, code) in mouseButtons) {
            if ((name in previous) != (name in next)) {
                Compositor.nativeSendSceneInput(3, code, if (name in next) 1 else 0)
            }
        }
        if (scrollNames.any { it in next && it !in previous }) scroll(SystemClock.uptimeMillis())
        if (!hasRepeats()) handler.removeCallbacks(repeat)
        else if (previous.keys.none(::repeats)) repeat.run()
        if ("SHOW_KEYBOARD" in next && "SHOW_KEYBOARD" !in previous) showKeyboard()
        if ("OPEN_NAVIGATION_MENU" in next && "OPEN_NAVIGATION_MENU" !in previous) openMenu()
    }

    private fun keyCodes(binding: String): List<Int> = when (binding) {
        "KEY_TILDE" -> listOf(42, 41)
        "ALT_ENTER" -> listOf(56, 28)
        else -> if (binding.startsWith("KEY:")) {
            listOfNotNull(binding.substringAfter(':').toIntOrNull()?.takeIf { it in 1..0x2ff })
        } else emptyList()
    }

    private fun repeats(name: String) = name.startsWith("MOUSE_MOVE_") || name in scrollNames
    private fun hasRepeats() = active.keys.any(::repeats)

    private fun scroll(now: Long) {
        for ((index, name) in scrollNames.withIndex()) {
            if (name in active) Compositor.nativeSendSceneInput(4, if (index == 0) -1 else 1, 0)
        }
        lastScroll = now
    }

    fun strength(target: String) = active[target] ?: 0f

    private companion object {
        val scrollNames = listOf("MOUSE_SCROLL_UP", "MOUSE_SCROLL_DOWN")
        val mouseButtons = mapOf("MOUSE_LEFT_BUTTON" to 0x110, "MOUSE_RIGHT_BUTTON" to 0x111, "MOUSE_MIDDLE_BUTTON" to 0x112)
    }
}
