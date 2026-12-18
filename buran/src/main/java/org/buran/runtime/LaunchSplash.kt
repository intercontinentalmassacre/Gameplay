package org.buran.runtime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The launch threshold: a quiet, control-free surface shown until the game draws.
 * Follows the Winlator boot screen — dim stage, restrained type, hairline progress —
 * without its cover artwork, which Buran cannot load.
 */
internal class LaunchSplash(context: Context, gameTitle: String?) : FrameLayout(context) {
    private val reduced = Settings.Global.getFloat(
        context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
    private val wordmark = TextView(context).apply {
        text = "BURAN"
        setTextColor(SECONDARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        letterSpacing = 0.18f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val title = TextView(context).apply {
        text = gameTitle?.takeIf { it.isNotBlank() }
        setTextColor(SECONDARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        letterSpacing = 0.01f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        visibility = if (gameTitle.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    private val stage = TextView(context).apply {
        setTextColor(FOREGROUND)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val progress = Hairline(context, reduced)
    private val hint = TextView(context).apply {
        text = context.getString(R.string.buran_launch_taking_longer)
        setTextColor(SECONDARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0f
        visibility = View.GONE
    }

    init {
        setBackgroundColor(BACKGROUND)
        val margin = dp(32)
        addView(wordmark, LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            marginStart = margin
            topMargin = margin
        })
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, LinearLayout.LayoutParams(-1, -2))
            addView(stage, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            addView(progress, LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(22) })
            addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        }
        addView(column, LayoutParams(-1, -2, Gravity.BOTTOM or Gravity.START).apply {
            marginStart = margin
            marginEnd = margin
            bottomMargin = margin
        })
        visibility = View.GONE
    }

    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon =
        PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)

    /** Shows a busy stage message, fading the line in when it changes. */
    fun stage(text: String) {
        val update = {
            if (stage.text != text) {
                stage.text = text
                if (!reduced) {
                    stage.alpha = 0f
                    stage.translationY = dp(6).toFloat()
                    stage.animate().alpha(1f).translationY(0f).setDuration(220).start()
                }
            }
        }
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            alpha = if (reduced) 1f else 0f
            if (!reduced) animate().alpha(1f).setDuration(200).start()
            update()
            scheduleHint()
        } else update()
    }

    /** Fails the launch: the surface stays up with the message and no progress. */
    fun fail(text: String) {
        cancelTimers()
        animate().cancel()
        stage.animate().cancel()
        progress.visibility = View.GONE
        hint.visibility = View.GONE
        stage.text = text
        stage.alpha = 1f
        stage.translationY = 0f
        visibility = View.VISIBLE
        alpha = 1f
    }

    /** Drops the surface once the session draws to the screen. */
    fun hide() {
        cancelTimers()
        if (visibility != View.VISIBLE) return
        if (reduced) {
            visibility = View.GONE
            return
        }
        animate().alpha(0f).setDuration(180).withEndAction { visibility = View.GONE }.start()
    }

    private fun scheduleHint() {
        cancelTimers()
        hint.alpha = 0f
        hint.visibility = View.GONE
        postDelayed(hintTask, HINT_DELAY)
        postDelayed(limitTask, LIMIT)
    }

    private fun cancelTimers() {
        removeCallbacks(hintTask)
        removeCallbacks(limitTask)
        hint.animate().cancel()
    }

    override fun onDetachedFromWindow() {
        cancelTimers()
        super.onDetachedFromWindow()
    }

    private val hintTask = Runnable {
        if (visibility != View.VISIBLE) return@Runnable
        hint.visibility = View.VISIBLE
        if (reduced) hint.alpha = 1f
        else hint.animate().alpha(1f).setDuration(400).start()
    }

    // shortcut: no reveal button, so an undetected window would stay covered; lift the cover anyway.
    private val limitTask = Runnable { hide() }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private class Hairline(context: Context, private val reduced: Boolean) : View(context) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B3438") }
        private val segment = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B4DDF5") }
        private var started = 0L
        private val advance = object : Runnable {
            override fun run() {
                invalidate()
                if (isShown) postOnAnimation(this)
            }
        }

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            started = SystemClock.uptimeMillis()
            if (!reduced) advance.run()
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(advance)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val height = height.toFloat()
            val radius = height / 2f
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height, radius, radius, track)
            val share = 0.28f
            val x = if (reduced) {
                0.36f
            } else {
                val phase = ((SystemClock.uptimeMillis() - started) % CYCLE) / CYCLE.toFloat()
                (phase * phase * (3f - 2f * phase)) * (1f + share) - share
            }
            val left = x * width
            val right = left + share * width
            if (right > 0f && left < width) {
                canvas.drawRoundRect(
                    left.coerceAtLeast(0f), 0f, right.coerceAtMost(width.toFloat()), height, radius, radius, segment,
                )
            }
        }
    }

    private companion object {
        const val HINT_DELAY = 15_000L
        const val LIMIT = 75_000L
        const val CYCLE = 1_600L
        val BACKGROUND = Color.parseColor("#181B1D")
        val FOREGROUND = Color.parseColor("#F2F2EC")
        val SECONDARY = Color.parseColor("#AFBABD")
    }
}
