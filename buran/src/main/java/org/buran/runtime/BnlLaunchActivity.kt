package org.buran.runtime

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Stage-1 Buran Native Loader launch: runs the packaged BNL probe without PRoot
 * and shows the supervisor report for the selected title.
 */
class BnlLaunchActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var body: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        body = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(32, 32, 32, 32)
            text = "Buran BNL: подготовка…"
        }
        setContentView(ScrollView(this).apply {
            addView(body)
            setBackgroundColor(Color.BLACK)
        })

        val appId = intent.getStringExtra("appId").orEmpty()
        worker.execute {
            val result = runCatching { BnlProbe.run(applicationContext) }
            runOnUiThread {
                body.text = buildString {
                    appendLine("Buran BNL — нативный запуск без PRoot")
                    appendLine("app: $appId")
                    appendLine()
                    result.fold(
                        onSuccess = { report ->
                            appendLine("итог: ${if (report.success) "OK" else "ошибка"}")
                            appendLine("bionic: ${report.bionic.success} ${report.bionic.message}")
                            appendLine("glibc: ${report.glibc.success} ${report.glibc.message}")
                            appendLine()
                            appendLine(report.summary)
                        },
                        onFailure = { appendLine("сбой: ${it.message}") },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        BnlProbe.cancel()
        super.onDestroy()
    }
}
