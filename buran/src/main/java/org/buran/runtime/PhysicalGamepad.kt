package org.buran.runtime

import android.content.Context
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.roundToInt

internal class PhysicalGamepad(
    context: Context,
    file: File?,
    openMenu: () -> Unit,
    showKeyboard: () -> Unit,
) : InputManager.InputDeviceListener {
    private val manager = checkNotNull(context.getSystemService(InputManager::class.java))
    private val shared = file?.let {
        System.loadLibrary("buran_gamepad")
        RandomAccessFile(it, "rw").use { backing ->
            backing.setLength(SHARED_SIZE)
            backing.channel.map(FileChannel.MapMode.READ_WRITE, 0, SHARED_SIZE)
        }
    }
    private val bindings = PhysicalControllerBindings(openMenu, showKeyboard)
    private val state = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
    private var deviceId: Int? = null
    val selectedDeviceId get() = deviceId
    private var keys = 0
    private var directions = 0
    private var active = false

    init {
        selectDevice()
    }

    fun listen() {
        manager.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))
        selectDevice()
    }

    fun close() {
        manager.unregisterInputDeviceListener(this)
        active = false
        deviceId = null
        reset()
    }

    fun setActive(enabled: Boolean) {
        if (active == enabled) return
        active = enabled
        if (!enabled) reset()
    }

    fun setBindings(profile: Bundle?) {
        bindings.configure(profile, deviceId?.let(manager::getInputDevice)?.descriptor)
        reset()
    }

    override fun onInputDeviceAdded(id: Int) {
        if (deviceId == null) selectDevice()
    }

    override fun onInputDeviceRemoved(id: Int) {
        if (deviceId == id) selectDevice()
    }

    override fun onInputDeviceChanged(id: Int) {
        if (deviceId == null || deviceId == id) selectDevice()
    }

    private fun selectDevice() {
        val current = deviceId?.let(manager::getInputDevice)
        deviceId = if (current?.isGamepad() == true) current.id else
            manager.inputDeviceIds.firstOrNull { manager.getInputDevice(it)?.isGamepad() == true }
        bindings.select(deviceId?.let(manager::getInputDevice)?.descriptor)
        reset()
    }

    fun key(event: KeyEvent): Boolean {
        if (!active || event.deviceId != deviceId ||
            !(event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_DPAD) ||
                event.isFromSource(InputDevice.SOURCE_JOYSTICK))
        ) return false
        val pressed = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }
        val trigger = triggerKeys.indexOf(event.keyCode)
        if (bindings.mapped) {
            // Android system keys can share the built-in controller's input device.
            if (event.keyCode !in buttonKeys && trigger == -1 && !bindings.hasSource(event.keyCode)) return false
            if (trigger == -1 || event.device?.triggerRange(trigger + 4) == null) {
                bindings.key(event.keyCode, pressed)
                publish()
            }
            return true
        }
        val button = buttonKeys.indexOf(event.keyCode)
        if (button >= 0) {
            val flag = 1 shl button
            keys = if (pressed) keys or flag else keys and flag.inv()
        } else {
            val device = event.device ?: return false
            if (trigger < 0) return false
            val axis = trigger + 4
            if (device.triggerRange(axis) == null) putAxis(axis, if (pressed) 1f else -1f)
        }
        publish()
        return true
    }

    fun motion(event: MotionEvent): Boolean {
        if (!active || event.deviceId != deviceId || event.actionMasked != MotionEvent.ACTION_MOVE ||
            !event.isFromSource(InputDevice.SOURCE_JOYSTICK)
        ) return false
        val device = event.device ?: return false
        val leftX = event.stick(MotionEvent.AXIS_X)
        val leftY = event.stick(MotionEvent.AXIS_Y)
        val rightX = event.stick(MotionEvent.AXIS_Z, MotionEvent.AXIS_RX)
        val rightY = event.stick(MotionEvent.AXIS_RZ, MotionEvent.AXIS_RY)
        val x = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val y = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        if (bindings.mapped) {
            val axisValues = floatArrayOf(
                -leftX, leftX, leftY, -leftY, -rightX, rightX, rightY, -rightY,
                -y, y, -x, x,
                event.trigger(device, 4) ?: 0f, event.trigger(device, 5) ?: 0f,
            )
            for (i in 0..7) if (axisValues[i] <= 0.15f) axisValues[i] = 0f
            for (i in 8..11) if (axisValues[i] <= 0.5f) axisValues[i] = 0f
            for (i in 12..13) if (axisValues[i] <= 0.01f) axisValues[i] = 0f
            bindings.motion(axisKeys, axisValues)
            publish()
            return true
        }
        putAxis(0, leftX)
        putAxis(1, leftY)
        putAxis(2, rightX)
        putAxis(3, rightY)
        for (axis in 4..5) {
            val value = event.trigger(device, axis) ?: continue
            putAxis(axis, value * 2f - 1f)
        }
        directions = (if (y < -0.5f) 1 shl 11 else if (y > 0.5f) 1 shl 12 else 0) or
            (if (x < -0.5f) 1 shl 13 else if (x > 0.5f) 1 shl 14 else 0)
        publish()
        return true
    }

    private fun reset() {
        bindings.clear()
        keys = 0
        directions = 0
        for (axis in 0..3) putAxis(axis, 0f)
        for (axis in 4..5) putAxis(axis, -1f)
        publish()
    }

    private fun putAxis(index: Int, value: Float) {
        state.putShort(index * 2, (value.coerceIn(-1f, 1f) * 32767).roundToInt().toShort())
    }

    private fun publish() {
        val backing = shared ?: return
        val buttons = if (bindings.mapped) {
            putAxis(0, bindings.strength("GAMEPAD_LEFT_THUMB_RIGHT") - bindings.strength("GAMEPAD_LEFT_THUMB_LEFT"))
            putAxis(1, bindings.strength("GAMEPAD_LEFT_THUMB_DOWN") - bindings.strength("GAMEPAD_LEFT_THUMB_UP"))
            putAxis(2, bindings.strength("GAMEPAD_RIGHT_THUMB_RIGHT") - bindings.strength("GAMEPAD_RIGHT_THUMB_LEFT"))
            putAxis(3, bindings.strength("GAMEPAD_RIGHT_THUMB_DOWN") - bindings.strength("GAMEPAD_RIGHT_THUMB_UP"))
            putAxis(4, bindings.strength("GAMEPAD_BUTTON_L2") * 2f - 1f)
            putAxis(5, bindings.strength("GAMEPAD_BUTTON_R2") * 2f - 1f)
            padButtons.foldIndexed(0) { i, mask, name ->
                if (bindings.strength("GAMEPAD_$name") > 0f) mask or (1 shl i) else mask
            }
        } else keys or directions
        for (i in buttonKeys.indices) state.put(12 + i, ((buttons shr i) and 1).toByte())
        // SDL uses up/right/down/left bits 1/2/4/8 in the byte after the buttons.
        val verticalHat = when ((buttons shr 11) and 3) {
            1 -> 1
            2 -> 4
            else -> 0
        }
        val horizontalHat = when ((buttons shr 13) and 3) {
            1 -> 8
            2 -> 2
            else -> 0
        }
        state.put(27, (verticalHat or horizontalHat).toByte())
        writeState(backing, state.array(), deviceId != null && bindings.padConnected)
    }

    private fun InputDevice.isGamepad() =
        !isVirtual && (supportsSource(InputDevice.SOURCE_GAMEPAD) || supportsSource(InputDevice.SOURCE_JOYSTICK))

    private fun InputDevice.triggerRange(axis: Int): InputDevice.MotionRange? {
        val (primary, fallback) = if (axis == 4) MotionEvent.AXIS_LTRIGGER to MotionEvent.AXIS_BRAKE else
            MotionEvent.AXIS_RTRIGGER to MotionEvent.AXIS_GAS
        return listOf(primary, fallback).firstNotNullOfOrNull { axis ->
            (getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) ?: getMotionRange(axis))?.takeIf { it.range > 0f }
        }
    }

    private fun MotionEvent.trigger(device: InputDevice, axis: Int) =
        device.triggerRange(axis)?.let { ((getAxisValue(it.axis) - it.min) / it.range).coerceIn(0f, 1f) }

    private fun MotionEvent.stick(axis: Int, fallback: Int = axis): Float {
        val range = device?.let { it.getMotionRange(axis, source) ?: it.getMotionRange(fallback, source) }
            ?: return 0f
        val value = getAxisValue(range.axis)
        return if (abs(value) <= range.flat) 0f else value
    }

    private external fun writeState(shared: ByteBuffer, state: ByteArray, connected: Boolean)

    companion object {
        const val FILE_NAME = "buran-local-pad.mem"
        const val SHARED_SIZE = 64L

        fun gameplaySharedFile(context: Context): File? = context.buranFilesDir.resolve("gamepad_shm/gamepad.mem")
            .takeIf { it.isFile && it.length() == SHARED_SIZE }

        private val buttonKeys = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        private val triggerKeys = intArrayOf(KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2)
        // Signed axis codes from Winlator profiles. Positive Y corresponds to a downward stick.
        private val axisKeys = intArrayOf(
            -1, -2, -3, -4, -5, -6, -7, -8,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        )
        private val padButtons = listOf(
            "BUTTON_A", "BUTTON_B", "BUTTON_X", "BUTTON_Y", "BUTTON_SELECT", "BUTTON_MODE", "BUTTON_START",
            "BUTTON_L3", "BUTTON_R3", "BUTTON_L1", "BUTTON_R1", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT",
        )
    }
}
