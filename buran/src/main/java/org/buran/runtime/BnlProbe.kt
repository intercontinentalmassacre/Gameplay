package org.buran.runtime

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Stage-1 Buran Native Loader diagnostic.
 *
 * Both runs use the real packaged artifacts and the Rust supervisor. The
 * Bionic run proves the control path in the Android ABI. The glibc run proves
 * that the packaged loader can start a separate Linux ARM64 process without
 * PRoot. There is deliberately no PRoot fallback.
 */
object BnlProbe {
    private const val TIMEOUT_MS = 30_000L
    private const val READY_TIMEOUT_MS = 10_000L

    enum class Mode(val wire: String) {
        BIONIC("bionic"),
        GLIBC("glibc"),
    }

    data class ModeResult(
        val mode: Mode,
        val success: Boolean,
        val message: String,
        val report: JSONObject?,
        val session: File,
    )

    data class Result(
        val success: Boolean,
        val summary: String,
        val reportFile: File,
        val bionic: ModeResult,
        val glibc: ModeResult,
    )

    private val lock = Any()
    @Volatile private var current: Process? = null
    @Volatile private var cancelled = false

    fun reportFile(context: Context): File =
        File(context.filesDir, "bnl/last-report.json")

    /** Stops the supervisor. Its probe and direct child are stopped by PDEATHSIG + the session process group. */
    fun cancel() {
        cancelled = true
        current?.let { runCatching { it.outputStream.close() } }
    }

    fun run(context: Context): Result = synchronized(lock) {
        cancelled = false
        val root = File(context.filesDir, "bnl").apply { mkdirs() }
        prune(root)
        val started = System.currentTimeMillis()
        val bionic = runMode(context, root, Mode.BIONIC)
        val glibc = runMode(context, root, Mode.GLIBC)
        val report = aggregate(context, bionic, glibc, System.currentTimeMillis() - started)
        val output = reportFile(context)
        output.parentFile?.mkdirs()
        val temporary = File(output.parentFile, "${output.name}.tmp")
        temporary.writeText(report.toString(2))
        if (!temporary.renameTo(output)) {
            output.writeText(report.toString(2))
            temporary.delete()
        }
        Result(
            success = report.optBoolean("success", false),
            summary = report.toString(2),
            reportFile = output,
            bionic = bionic,
            glibc = glibc,
        )
    }

    private fun runMode(context: Context, root: File, mode: Mode): ModeResult {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val names = when (mode) {
            Mode.BIONIC -> arrayOf(
                "libbnl_bionic_probe.so",
                "libbnl_bionic_child.so",
                "libbnl_bionic_dso.so",
            )
            Mode.GLIBC -> arrayOf(
                "libbnl_ld.so",
                "libbnl_libc.so",
                "libbnl_probe.so",
                "libbnl_child.so",
                "libbnl_dso.so",
            )
        }
        val session = File(root, "${mode.wire}-${UUID.randomUUID()}").apply { mkdirs() }
        val token = UUID.randomUUID().toString().replace("-", "")
        val resource = File(session, "resource.txt")
        resource.writeText("BNL_RESOURCE=$token\n")
        val stdout = File(session, "stdout.txt")
        val stderr = File(session, "stderr.txt")
        val runner = File(native, "libburan.so")

        val missing = (names + "libburan.so").filter { !File(native, it).isFile }
        if (missing.isNotEmpty()) {
            val report = failureReport(mode, session, "missing packaged artifacts: ${missing.joinToString()}")
            writeReport(session, report)
            return ModeResult(mode, false, "missing packaged artifacts: ${missing.joinToString()}", report, session)
        }

        val loader = when (mode) {
            Mode.BIONIC -> File(native, "libbnl_bionic_probe.so")
            Mode.GLIBC -> File(native, "libbnl_ld.so")
        }
        val probe = when (mode) {
            Mode.BIONIC -> File(native, "libbnl_bionic_probe.so")
            Mode.GLIBC -> File(native, "libbnl_probe.so")
        }
        val child = when (mode) {
            Mode.BIONIC -> File(native, "libbnl_bionic_child.so")
            Mode.GLIBC -> File(native, "libbnl_child.so")
        }
        val dso = when (mode) {
            Mode.BIONIC -> File(native, "libbnl_bionic_dso.so")
            Mode.GLIBC -> File(native, "libbnl_dso.so")
        }
        val command = listOf(
            runner.path, "bnl-run", mode.wire, session.path, native.path, loader.path,
            probe.path, child.path, dso.path, resource.path, token,
            TIMEOUT_MS.toString(), READY_TIMEOUT_MS.toString(),
        )

        var process: Process? = null
        var failure: String? = null
        try {
            process = ProcessBuilder(command).apply {
                environment().clear()
                environment()["BNL_WATCH_STDIN"] = "1"
            }
                .directory(session)
                .redirectOutput(stdout)
                .redirectError(stderr)
                .start()
            current = process
            if (cancelled) process.outputStream.close()
            val finished = process.waitFor(TIMEOUT_MS + 10_000, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
                failure = "supervisor did not exit"
            }
        } catch (error: Exception) {
            failure = error.message ?: error.javaClass.simpleName
        } finally {
            current = null
            process?.let { runCatching { it.outputStream.close() } }
            if (process?.isAlive == true) process.destroyForcibly()
        }

        val report = readReport(File(session, "report.json"))
            ?: failureReport(
                mode,
                session,
                failure ?: stderr.tail().ifBlank { "supervisor produced no report" },
            ).also {
                if (cancelled) it.put("cancelled", true)
                writeReport(session, it)
            }
        if (failure != null && report.optString("error").isBlank()) {
            report.put("ok", false)
            report.put("error", failure)
        }
        val success = report.optBoolean("ok", false)
        val message = if (success) {
            "${mode.wire} probe completed in ${report.optLong("durationMs")} ms"
        } else {
            val stage = report.optJSONArray("stages")
                ?.let { stages ->
                    (0 until stages.length()).map { stages.getJSONObject(it) }
                        .firstOrNull { it.optString("status") == "fail" }
                }
            "${mode.wire} probe failed: " +
                (stage?.optString("detail")?.takeIf(String::isNotBlank)
                    ?: report.optString("error").takeIf(String::isNotBlank)
                    ?: "no report")
        }
        return ModeResult(mode, success, message, report, session)
    }

    private fun aggregate(
        context: Context,
        bionic: ModeResult,
        glibc: ModeResult,
        durationMs: Long,
    ): JSONObject {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val artifacts = JSONObject()
        for (name in listOf(
            "libburan.so", "libbnl_ld.so", "libbnl_libc.so",
            "libbnl_probe.so", "libbnl_child.so", "libbnl_dso.so",
            "libbnl_bionic_probe.so", "libbnl_bionic_child.so", "libbnl_bionic_dso.so",
        )) {
            artifacts.put(name, artifact(File(native, name)))
        }
        return JSONObject()
            .put("schemaVersion", 1)
            .put("success", bionic.success && glibc.success)
            .put("generatedAt", Instant.now().toString())
            .put("durationMs", durationMs)
            .put("device", JSONObject()
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("android", Build.VERSION.RELEASE)
                .put("sdkInt", Build.VERSION.SDK_INT)
                .put("targetSdk", context.applicationInfo.targetSdkVersion)
                .put("abis", Build.SUPPORTED_ABIS.joinToString(","))
                .put("pageSize", pageSize()))
            .put("app", JSONObject()
                .put("packageName", context.packageName)
                .put("versionName", runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull() ?: "unknown"))
            .put("artifacts", artifacts)
            .put("bionic", bionic.report ?: failureReport(Mode.BIONIC, bionic.session, bionic.message))
            .put("glibc", glibc.report ?: failureReport(Mode.GLIBC, glibc.session, glibc.message))
    }

    private fun artifact(file: File): JSONObject {
        val value = JSONObject().put("path", file.path).put("size", file.length())
        if (!file.isFile) {
            value.put("missing", true)
            return value
        }
        value.put("sha256", digest(file))
        return value
    }

    private fun digest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun pageSize(): Long = try {
        Os.sysconf(OsConstants._SC_PAGESIZE)
    } catch (_: Exception) {
        -1L
    }

    private fun readReport(file: File): JSONObject? = runCatching {
        if (file.isFile) JSONObject(file.readText()) else null
    }.getOrNull()

    private fun writeReport(session: File, report: JSONObject) {
        runCatching { File(session, "report.json").writeText(report.toString(2)) }
    }

    private fun failureReport(mode: Mode, session: File, message: String): JSONObject = JSONObject()
        .put("ok", false)
        .put("schemaVersion", 1)
        .put("mode", mode.wire)
        .put("sessionId", session.name)
        .put("durationMs", 0)
        .put("error", message)
        .put("stages", org.json.JSONArray())

    private fun File.tail(): String = runCatching {
        if (!isFile) return ""
        RandomAccessFile(this, "r").use { file ->
            val length = file.length()
            val start = maxOf(0L, length - 8192)
            file.seek(start)
            val bytes = ByteArray((length - start).toInt())
            file.readFully(bytes)
            bytes.toString(Charsets.UTF_8)
        }
    }.getOrDefault("")

    private fun prune(root: File) {
        val sessions = root.listFiles()
            ?.filter { it.isDirectory && it.name.contains('-') }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        sessions.drop(2).forEach { it.deleteTreeNoFollow() }
    }
}
