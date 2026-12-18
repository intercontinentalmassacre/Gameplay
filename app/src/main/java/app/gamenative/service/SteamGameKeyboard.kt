package app.gamenative.service

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import androidx.annotation.Keep
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.*

/** Only active for a session using the headless Wine client. */
@Keep
object SteamGameKeyboard {
    private suspend fun exchange(command: String): String? = withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", 57349), 750)
                socket.soTimeout = 1000
                socket.getOutputStream().write((command + "\n").toByteArray())
                val reader = socket.getInputStream().bufferedReader()
                val line = StringBuilder()
                while (line.length < 32768) {
                    val ch = reader.read()
                    if (ch < 0 || ch == 10) return@withContext line.toString().trimEnd()
                    line.append(ch.toChar())
                }
                null
            }
        } catch (_: java.io.IOException) { null }
    }

    @JvmStatic
    fun watch(activity: Activity, showKeyboard: Runnable): Closeable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var dialog: AlertDialog? = null
        scope.launch {
            var handled = -1L
            var floating = false
            var seen = false
            var reply: String? = null
            while (isActive) {
                delay(500)
                if (activity.isFinishing || activity.isDestroyed) break
                val response = reply
                if (response != null) {
                    if (SteamHostKeyboardProtocol.isSettled(exchange(response))) reply = null
                    continue
                }
                val poll = SteamHostKeyboardProtocol.parsePollReply(exchange("KBD"))
                if (poll == SteamHostKeyboardPoll.Unsupported) break
                val request = (poll as? SteamHostKeyboardPoll.State)?.request ?: continue
                if (request is SteamHostKeyboardRequest.Idle) {
                    dialog?.dismiss()
                    dialog = null
                    floating = false
                    continue
                }
                if (request.seq == handled) {
                    if (floating) {
                        val visible = ViewCompat.getRootWindowInsets(activity.window.decorView)
                            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                        if (seen && !visible) {
                            reply = "KCLOSE $handled"
                            floating = false
                        }
                        seen = seen || visible
                    }
                    continue
                }
                if (!activity.hasWindowFocus() && dialog == null) continue
                dialog?.dismiss()
                handled = request.seq
                floating = request is SteamHostKeyboardRequest.Floating
                seen = false
                if (floating) showKeyboard.run()
                if (request is SteamHostKeyboardRequest.Modal) {
                    // The loopback protocol has no peer authentication.
                    if (request.isPassword) {
                        reply = "KCLOSE $handled"
                        continue
                    }
                    val input = EditText(activity).apply {
                        inputType = InputType.TYPE_CLASS_TEXT or when {
                            request.isMultiLine -> InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            else -> InputType.TYPE_TEXT_VARIATION_NORMAL
                        }
                        isSaveEnabled = false
                        setText(SteamHostKeyboardProtocol.limitLength(request.existingText, request.maxChars))
                        setSelection(text.length)
                    }
                    dialog = AlertDialog.Builder(activity)
                        .setTitle("Steam")
                        .setMessage(request.description)
                        .setView(input)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val text = SteamHostKeyboardProtocol.limitLength(input.text.toString(), request.maxChars)
                            reply = "KTEXT $handled " + SteamHostKeyboardProtocol.encode(text)
                        }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> reply = "KCLOSE $handled" }
                        .setOnCancelListener { reply = "KCLOSE $handled" }
                        .create().apply {
                            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
                            input.requestFocus()
                            show()
                        }
                }
            }
        }
        return Closeable { scope.cancel(); dialog?.dismiss() }
    }
}
