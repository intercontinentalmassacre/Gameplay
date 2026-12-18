package app.gamenative.service.rockstar

import android.content.Context
import android.webkit.CookieManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import app.gamenative.Crypto
import java.io.File
import org.json.JSONObject
import timber.log.Timber

data class RockstarCredentials(
    val scAuthToken: String,
    val obtainedAt: Long,
    val nickname: String,
    val rockstarId: String,
    /*
     * The gateway also returns these. They are what the sign-in page's "keep me signed in" box
     * controls, and they are the means of getting a fresh ScAuthToken later without sending the
     * user back through the form -- ScAuthTokens expire, so throwing them away would turn every
     * expiry into a full re-login. Kept for that, not used yet.
     */
    val loginGuid: String = "",
    val rememberedMachineToken: String = "",
    val launcherTicket: String = "",
)

/**
 * Rockstar account session for the Social Club stub.
 *
 * The stub mints its ROS ticket with CreateTicketScAuthToken2, which needs an ScAuthToken. Minting
 * from Steam ownership instead was tried and rejected (CreateTicketScSteam2 returns HTTP 400 for
 * both ticket encodings while the same ticket is accepted by GetEntitlements), so a Rockstar
 * sign-in is required and this is where it happens.
 *
 * WHAT IS NOT YET KNOWN: exactly where the token surfaces in the /sdk flow. The launcher's page
 * uses reCAPTCHA Enterprise and a Castle token added by its own fetchJson, and earlier work
 * recorded a `gn_code` cookie exchanged at /api/connect/gateway on the launcher host. Rather than
 * guess, [observe] records every navigation and every cookie on the Rockstar hosts so one real
 * sign-in shows where it appears, and [findToken] accepts the candidates we know how to spot.
 * Until that is confirmed against a real sign-in, treat capture as unproven.
 */
object RockstarAuthManager {
    private val sessions = app.gamenative.service.AtomicSessionStore<RockstarCredentials>(::encode, ::decode)
    internal fun version() = sessions.version()

    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * A code from a previous attempt is worse than none: it looks valid, is picked up immediately,
     * and the exchange fails with 401 because it expired minutes ago. Drop it before starting.
     */
    fun clearHandoffCookie() {
        val cm = CookieManager.getInstance()
        for (h in listOf(SIGNIN_URL, LAUNCHER_URL, "https://.rockstargames.com")) {
            runCatching {
                cm.setCookie(h, "${RockstarConstants.HANDOFF_COOKIE}=; Max-Age=0; path=/")
                cm.setCookie(h, "${RockstarConstants.HANDOFF_COOKIE}=; Max-Age=0; path=/; domain=.rockstargames.com")
            }
        }
        runCatching { cm.flush() }
        Timber.i("Rockstar sign-in: cleared any stale %s cookie", RockstarConstants.HANDOFF_COOKIE)
    }

    private const val SIGNIN_URL = "https://signin.rockstargames.com"
    private const val LAUNCHER_URL = "https://rgl.rockstargames.com"

    /**
     * Exchange the auth code for the token.
     *
     * Done here rather than by pointing the WebView at the launcher origin: that origin's root
     * answers a plain browser with 403, so navigating there strands the user on an error page.
     * The request still needs that origin's cookies, which are read from the WebView's store.
     *
     * The fingerprint parameter's encoding is unconfirmed, so the status and the response's field
     * names are reported whatever happens.
     */
    suspend fun exchange(authCode: String, fingerprintJson: String): Result<RockstarCredentials> = withContext(Dispatchers.IO) {
        val cookies = runCatching { CookieManager.getInstance().getCookie(LAUNCHER_URL) }.getOrNull().orEmpty()
        val url = RockstarConstants.gatewayUrl(
            java.net.URLEncoder.encode(authCode, "UTF-8"),
            java.net.URLEncoder.encode(fingerprintJson, "UTF-8"),
        )
        val req = Request.Builder()
            .url(url)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$LAUNCHER_URL/")
            .header("Origin", LAUNCHER_URL)
            .apply { if (cookies.isNotEmpty()) header("Cookie", cookies) }
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val names = runCatching { org.json.JSONObject(body).keys().asSequence().joinToString(",") }
                    .getOrDefault("not json")
                Timber.i("Rockstar sign-in: gateway status=%d fields=[%s] body=%d bytes",
                    resp.code, names, body.length)
                val j = runCatching { org.json.JSONObject(body) }.getOrNull()
                val token = j?.optString("ScAuthToken")?.ifEmpty { j.optString("scAuthToken") }.orEmpty()
                if (token.isEmpty() || !looksLikeScAuthToken(token)) {
                    throw IllegalStateException("gateway ${resp.code}, fields [$names]")
                }
                RockstarCredentials(
                    token, System.currentTimeMillis(), "", "",
                    j?.optString("LoginGuid").orEmpty(),
                    j?.optString("RememberedMachineToken").orEmpty(),
                    j?.optString("LauncherTicket").orEmpty(),
                )
            }
        }
    }

    private fun credentialsFile(context: Context) = File(context.filesDir, RockstarConstants.CREDENTIALS_FILE)

    fun isLoggedIn(context: Context): Boolean = load(context) != null

    fun nickname(context: Context): String? = load(context)?.nickname

    suspend fun logout(context: Context) {
        sessions.clear(credentialsFile(context))
        RockstarLaunchSupport.clearPlacedTokens(context)
    }

    fun buildLoginUrl(): String = RockstarConstants.signInUrl()

    fun looksLikeScAuthToken(value: String) = RockstarConstants.TOKEN_SHAPE.matches(value)

    internal fun store(context: Context, creds: RockstarCredentials, version: Long): Result<Unit> = runCatching {
        check(sessions.commit(credentialsFile(context), version, creds)) { "Rockstar session changed" }
    }

    private fun encode(creds: RockstarCredentials): ByteArray {
        val json = JSONObject()
            .put("sc_auth_token", creds.scAuthToken)
            .put("obtained_at", creds.obtainedAt)
            .put("nickname", creds.nickname)
            .put("rockstar_id", creds.rockstarId)
            .put("login_guid", creds.loginGuid)
            .put("remembered_machine_token", creds.rememberedMachineToken)
            .put("launcher_ticket", creds.launcherTicket)
            .toString()
        return Crypto.encrypt(json.toByteArray())
    }

    fun load(context: Context): RockstarCredentials? = runCatching {
        sessions.load(credentialsFile(context))
    }.onFailure { Timber.w("Rockstar session unavailable (%s)", it.javaClass.simpleName) }.getOrNull()

    private fun decode(bytes: ByteArray): RockstarCredentials {
        val json = JSONObject(String(Crypto.decrypt(bytes)))
        return RockstarCredentials(
            scAuthToken = json.getString("sc_auth_token"),
            obtainedAt = json.getLong("obtained_at"),
            nickname = json.optString("nickname"),
            rockstarId = json.optString("rockstar_id"),
            loginGuid = json.optString("login_guid"),
            rememberedMachineToken = json.optString("remembered_machine_token"),
            launcherTicket = json.optString("launcher_ticket"),
        )
    }
}
