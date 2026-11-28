package org.buran.runtime

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.InputDevice
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.concurrent.thread
import kotlin.math.max

/** Reads SDL feedback from slot zero of the same evshim segment that supplies Wine's input. */
internal class BuranPadRumble(
    private val context: Context, file: File, settings: Bundle?, private val controllerId: () -> Int?,
) {
    private val mode = settings?.getString("vibrationMode") ?: "controller"
    private val intensity = (settings?.getInt("vibrationIntensity", 100) ?: 100).coerceIn(0, 100)
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var active = false
    private var motor: Vibrator? = null

    init {
        if (intensity > 0 && mode != "off") {
            val buffer = RandomAccessFile(file, "r").use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, 0, PhysicalGamepad.SHARED_SIZE)
            }.order(ByteOrder.LITTLE_ENDIAN)
            thread(name = "Buran rumble", isDaemon = true) {
                var seq = 0
                while (!closed) {
                    val next = awaitSequence(buffer, seq)
                    if (seq == next) continue
                    seq = next
                    val strength = max(buffer.getShort(32).toInt() and 65535, buffer.getShort(34).toInt() and 65535)
                    ui.post { if (!closed && active) applyStrength(strength) }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyStrength(strength: Int) {
        val target = if (mode == "device") context.getSystemService(Vibrator::class.java)
            else controllerId()?.let { InputDevice.getDevice(it)?.vibrator }
        if (strength == 0 || motor != target) stopMotor()
        if (strength == 0 || target?.hasVibrator() != true) return
        val amplitude = (strength.toLong() * intensity * 255 / (65535 * 100)).toInt().coerceIn(1, 255)
        target.vibrate(VibrationEffect.createWaveform(longArrayOf(1000L), intArrayOf(amplitude), 0))
        motor = target
    }

    private fun stopMotor() { motor?.cancel(); motor = null }

    fun setActive(value: Boolean) {
        active = value
        if (!value) stopMotor()
    }

    fun close() {
        closed = true
        setActive(false)
    }

    private external fun awaitSequence(buffer: ByteBuffer, previous: Int): Int
}
