/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 *
 * Created by Rahmatul Usra.
 *
 * Website: https://xsrazy.com
 * GitHub:  https://github.com/xsrazy
 * Email:   email@xsrazy.com
 *
 * Licensed under the Apache License, Version 2.0.
 */
package tech.musespace.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.io.File
import java.net.URL

/**
 * The quota read over plain HTTPS, outside the WebView (v1.5.31).
 *
 * The in-page fetch route kept failing on the phone even after the
 * extractor and the discovery steps were brought in line with the
 * two open-source muse.ai readers, so this route does what those
 * readers actually do: it talks to muse.ai with a raw HTTP client,
 * carrying the session's own cookies from this process's WebView
 * profile, a desktop Chrome user agent, and the same-origin fetch
 * headers. No WebView, no page, no CORS, no in-page fetch quirks.
 *
 * The flow mirrors ldjx7/multi-agent-account-manager
 * (src-tauri/src/protocol_muse.rs: fetch_account_status,
 * discover_muse_sub_action_id, post_muse_sub_action, muse_headers)
 * and steipete/CodexBar (museai.js fetchUsage + discover):
 *
 * 1. Take the cookie header for https://muse.ai from the
 *    CookieManager of this process (each account process owns
 *    its own WebView profile, so these are this account's
 *    cookies). No cookies at all means the account is not
 *    signed in here.
 * 2. GET the homepage. A 401/403, a redirect to auth.muse.ai,
 *    or a logged-out prelude in the body means signed out.
 * 3. Discover the subscription action id: first the ldjx7 way
 *    (up to 12 chunk paths under `/_next/static/` from the
 *    homepage, each fetched and scanned with [extractActionId]),
 *    then the CodexBar way (the settings loader: find the module that
 *    preloads settings, fetch its loader's settings chunks, scan
 *    those). The pinned fallback id is the last resort.
 * 4. POST the action to https://muse.ai/ with the body
 *    `[{"includeAgreement":true}]` and the full header set the
 *    references use (Next-Action, Accept text/x-component,
 *    Content-Type text/plain;charset=UTF-8, Origin, Referer,
 *    Sec-Fetch-Site/Mode/Dest, desktop user agent). A 400, 404
 *    or 409 means the id went stale: rediscover once and retry
 *    the POST once with the fresh id.
 * 5. Parse the answer with [SubscriptionParser.parseRaw], the
 *    same parser the in-page route feeds.
 *
 * Everything runs on a background thread; the result is posted
 * back on the main thread. Cookies, tokens and response bodies
 * are never logged. The overall attempt is bounded at ~60s so a
 * slow network cannot outlive the reader's own stage timeout.
 */
object HttpUsageReader {

    /** Outcome of one HTTP quota attempt. */
    sealed interface Result {
        /** A reading was parsed out of a 2xx action answer. */
        data class Success(val reading: UsageParser.Reading, val http: Int) : Result
        /** Signed out. [definitive] only when the server
         *  explicitly rejected a request that carried this
         *  account's cookies; an empty cold cookie store is
         *  ambiguous and must never stamp an account dead. */
        data class NotSignedIn(
            val http: Int,
            val definitive: Boolean = false,
        ) : Result
        /** Anything else: [reason] is a UsageReader failure key, [http] the last HTTP status seen (0 when no answer came back). */
        data class Failed(val reason: String, val http: Int) : Result
        /** Build 98 pola ldjx7: auth/check membuktikan sesi
         *  hidup, kuota gagal dibaca. Hidup tetap hidup;
         *  kuota tidak terbaca tidak pernah memvonis mati. */
        data class Alive(val reason: String, val http: Int) : Result
    }

    private const val ORIGIN = "https://muse.ai"
    private const val AUTH_HOST = "auth.muse.ai"

    /** Desktop Chrome 143 on macOS, exactly as CodexBar sends it. */
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/143.0.0.0 Safari/537.36"

    /** The pinned fallback id, the upstream default (ldjx7, CodexBar). */
    private const val FALLBACK_ID = "40e0249eeae158685b6a8d0c3b203f53dd4f2c7d63"

    /** The one argument the proven readers send with the action. */
    private const val POST_BODY = "[{\"includeAgreement\":true}]"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val OVERALL_BUDGET_MS = 30_000L

    /** A response body is never read past this; CodexBar caps its discovery text at 8 MB. */
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024

    private const val REASON_ACTION_ID_NOT_FOUND = "action-id-not-found"
    private const val REASON_ACTION_REQUEST_FAILED = "action-request-failed"
    private const val REASON_ACTION_PARSE_FAILED = "action-parse-failed"

    private val mainHandler = Handler(Looper.getMainLooper())

    data class AuthProof(
        val signedIn: Boolean,
        val definitiveSignedOut: Boolean,
        val http: Int,
        val retryAfterMs: Long = 0L,
        val viewerId: String? = null,
        val email: String? = null,
        val reading: UsageParser.Reading? = null,
    )

    /** Bukti login dari server (build 98, pola ldjx7
     *  protocol_muse.rs auth_check): POST /api/auth/check
     *  ok=true = hidup walau kuota gagal; mati hanya
     *  penolakan auth/check terkonfirmasi dua kali dengan
     *  cookie dibaca ulang. 403 WAF/bot = ambigu.
     *  Email/viewer tidak ditebak dari jalur ini. */
    fun checkAuth(context: Context, callback: (AuthProof) -> Unit) {
        read(context) { result ->
            callback(
                when (result) {
                    is Result.Success -> AuthProof(
                        signedIn = true,
                        definitiveSignedOut = false,
                        http = result.http,
                        reading = result.reading,
                    )
                    is Result.NotSignedIn -> AuthProof(
                        signedIn = false,
                        definitiveSignedOut = result.definitive,
                        http = result.http,
                    )
                    is Result.Alive -> AuthProof(
                        signedIn = true,
                        definitiveSignedOut = false,
                        http = result.http,
                    )
                    is Result.Failed -> AuthProof(
                        signedIn = false,
                        definitiveSignedOut = false,
                        http = result.http,
                        retryAfterMs =
                            if (result.http == 429) 30_000L else 0L,
                    )
                },
            )
        }
    }

    /** Runs one HTTP quota attempt off the main thread. */
    fun read(callback: (Result) -> Unit) = read(null, callback)

    fun read(context: Context?, callback: (Result) -> Unit) {
        val app = context?.applicationContext
        Thread {
            val result = try {
                run(app)
            } catch (_: Exception) {
                Result.Failed(REASON_ACTION_REQUEST_FAILED, 0)
            }
            mainHandler.post { callback(result) }
        }.start()
    }

    /** Action id is a public site constant, identical for
     *  every account. Cache it in shared filesDir so 32
     *  account processes do not each rescan up to 108 JS
     *  chunks sequentially (build 96: every read burned its
     *  whole budget in discovery, then fell back in-page
     *  and timed out; token/reset never landed). */
    private fun cachedActionId(app: Context?): String? = try {
        app?.let {
            File(it.filesDir, "action_id.txt").readText().trim()
                .takeIf { id -> id.length in 32..64 &&
                    id.all { ch -> ch.isDigit() ||
                        ch in 'a'..'f' || ch in 'A'..'F' } }
        }
    } catch (_: Exception) { null }

    private fun saveActionId(app: Context?, id: String) {
        try {
            app?.let {
                val f = File(it.filesDir, "action_id.txt")
                val tmp = File(it.filesDir, "action_id.tmp")
                tmp.writeText(id); tmp.renameTo(f)
            }
        } catch (_: Exception) { }
    }

    private fun run(app: Context?): Result {
        val deadline = System.currentTimeMillis() + OVERALL_BUDGET_MS
        // Cold process: the cookie store loads off disk
        // asynchronously (proven in session export, which
        // polls 5s). A single instant read returns empty
        // for a live session, and build 96 turned that into
        // a dead verdict. Poll like the export does.
        var cookie = ""
        val cookieDeadline =
            System.currentTimeMillis() + 5_000L
        while (cookie.isEmpty() &&
            System.currentTimeMillis() < cookieDeadline) {
            cookie = try {
                CookieManager.getInstance()
                    .getCookie("$ORIGIN/")?.trim().orEmpty()
            } catch (_: Exception) { "" }
            if (cookie.isEmpty()) {
                try { Thread.sleep(250) }
                catch (_: InterruptedException) { break }
            }
        }
        if (cookie.isEmpty()) {
            // Pola ldjx7: cookie kosong/belum terbaca bukan
            // vonis; status lama dipertahankan caller.
            return Result.NotSignedIn(0, definitive = false)
        }
        // Build 98: auth/check dulu (ldjx7 fetch_account_status
        // memanggil auth_check sebelum kuota). Mati terkonfirmasi
        // dua kali dengan cookie segar = satu-satunya vonis
        // mati jalur HTTP. Hidup = lanjut kuota, dan kegagalan
        // kuota sesudahnya tidak menurunkan status.
        var auth = authCheck(cookie, deadline)
        if (auth == AuthVerdict.DEAD) {
            val fresh = readCookieFresh()
            if (fresh.isNotEmpty()) cookie = fresh
            auth = authCheck(cookie, deadline)
            if (auth == AuthVerdict.DEAD) {
                return Result.NotSignedIn(401, definitive = true)
            }
        }
        val authAlive = auth == AuthVerdict.ALIVE
        // Fast path: one POST with the cached/pinned id.
        // Only a stale-id answer pays for discovery.
        var actionId = cachedActionId(app) ?: FALLBACK_ID
        var post = postAction(cookie, actionId, deadline)
            ?: return if (authAlive) Result.Alive(
                REASON_ACTION_REQUEST_FAILED, 0)
            else Result.Failed(REASON_ACTION_REQUEST_FAILED, 0)
        if (isStale(post)) {
            val home = get("$ORIGIN/", cookie, "text/html", deadline)
                ?: return if (authAlive) Result.Alive(
                    REASON_ACTION_REQUEST_FAILED, 0)
                else Result.Failed(
                    REASON_ACTION_REQUEST_FAILED, 0)
            if (home.status != HttpURLConnection.HTTP_OK) {
                // Discovery gagal = situs berubah/ambigu
                // (CodexBar #5735), bukan sesi mati.
                return if (authAlive) Result.Alive(
                    REASON_ACTION_REQUEST_FAILED, home.status)
                else Result.Failed(
                    REASON_ACTION_REQUEST_FAILED, home.status)
            }
            actionId = discover(cookie, home.body, deadline)
            post = postAction(cookie, actionId, deadline)
                ?: return if (authAlive) Result.Alive(
                    REASON_ACTION_REQUEST_FAILED, 0)
                else Result.Failed(
                    REASON_ACTION_REQUEST_FAILED, 0)
            if (isStale(post)) {
                return if (authAlive) Result.Alive(
                    REASON_ACTION_ID_NOT_FOUND, post.status)
                else Result.Failed(
                    REASON_ACTION_ID_NOT_FOUND, post.status)
            }
        }
        if (isSignedOut(post) && !authAlive) {
            // Subscription 401/403/loggedOut tanpa auth/check
            // hidup = ambigu (403 bisa bot protection,
            // quota-canvas; cookie header bisa belum memuat
            // cookie auth walau WebView login). Bukan vonis.
            return Result.NotSignedIn(
                post.status, definitive = false)
        }
        if (post.status !in 200..299) {
            return if (authAlive) Result.Alive(
                REASON_ACTION_REQUEST_FAILED, post.status)
            else Result.Failed(
                REASON_ACTION_REQUEST_FAILED, post.status)
        }
        val reading = SubscriptionParser.parseRaw(post.body)
            ?: return if (authAlive) Result.Alive(
                REASON_ACTION_PARSE_FAILED, post.status)
            else Result.Failed(
                REASON_ACTION_PARSE_FAILED, post.status)
        saveActionId(app, actionId)
        return Result.Success(reading, post.status)
    }

    private enum class AuthVerdict { ALIVE, DEAD, AMBIGUOUS }

    private fun readCookieFresh(): String {
        var c = ""
        val dl = System.currentTimeMillis() + 3_000L
        while (c.isEmpty() && System.currentTimeMillis() < dl) {
            c = try {
                CookieManager.getInstance()
                    .getCookie("$ORIGIN/")?.trim().orEmpty()
            } catch (_: Exception) { "" }
            if (c.isEmpty()) {
                try { Thread.sleep(250) }
                catch (_: InterruptedException) { break }
            }
        }
        return c
    }

    /** Pola ldjx7 auth_check: POST /api/auth/check {}.
     *  401 = mati. 403 body WAF/HTML = ambigu (proxy/risk),
     *  403 non-WAF = mati. JSON ok=true hidup, JSON valid
     *  ok!=true mati. Network/non-JSON = ambigu, status
     *  lama tidak disentuh. */
    private fun authCheck(cookie: String, deadline: Long): AuthVerdict {
        val conn = open("$ORIGIN/api/auth/check", deadline)
            ?: return AuthVerdict.AMBIGUOUS
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("Origin", ORIGIN)
            conn.setRequestProperty("Referer", "$ORIGIN/")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Sec-Fetch-Site", "same-origin")
            conn.setRequestProperty("Sec-Fetch-Mode", "cors")
            conn.setRequestProperty("Sec-Fetch-Dest", "empty")
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            val body = "{}".toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val resp = readResponse(conn)
            val lower = resp.body.lowercase()
            val waf = listOf(
                "<!doctype", "<html", "just a moment",
                "cloudflare", "attention required", "captcha",
                "access denied",
            ).any { it in lower }
            return when {
                resp.status == 401 -> AuthVerdict.DEAD
                resp.status == 403 ->
                    if (waf) AuthVerdict.AMBIGUOUS
                    else AuthVerdict.DEAD
                resp.finalUrl.host.equals(
                    AUTH_HOST, ignoreCase = true) ->
                    AuthVerdict.AMBIGUOUS
                else -> {
                    val ok = try {
                        org.json.JSONObject(resp.body)
                            .optBoolean("ok", false)
                    } catch (_: Exception) { null }
                    when (ok) {
                        true -> AuthVerdict.ALIVE
                        false -> AuthVerdict.DEAD
                        null -> AuthVerdict.AMBIGUOUS
                    }
                }
            }
        } catch (_: Exception) {
            return AuthVerdict.AMBIGUOUS
        } finally {
            conn.disconnect()
        }
    }

    /** A 400, 404 or 409 means the action id went stale (CodexBar #5051). */
    private fun isStale(resp: HttpResp): Boolean =
        resp.status == 400 || resp.status == 404 || resp.status == 409

    /**
     * CodexBar's signed-out test: a 401/403, a redirect landing
     * on auth.muse.ai, or a logged-out prelude in the body.
     */
    private fun isSignedOut(resp: HttpResp): Boolean {
        if (resp.status == 401 || resp.status == 403) return true
        if (resp.finalUrl.host.equals(AUTH_HOST, ignoreCase = true)) return true
        // The prelude arrives with its quotes escaped in Flight
        // text; normalise the escaping before matching.
        val normalised = resp.body.replace("\\\"", "\"")
        return normalised.contains("\"prelude\":{\"user\":{\"kind\":\"loggedOut\"")
    }

    /**
     * Discovers the action id from the homepage body just
     * fetched: the ldjx7 homepage-chunk scan first, then the
     * CodexBar settings loader. The pinned fallback id is the
     * last resort.
     */
    private fun discover(cookie: String, homeBody: String, deadline: Long): String {
        // Build 98 pola CodexBar/token-monitor Des 2026:
        // fetchSubscriptionAction pindah ke page chunk
        // (chunk ke-81/119), scan page chunk dulu batch 8
        // maks 192 TANPA cookie, settings loader fallback.
        // Discovery gagal bukan vonis mati.
        val paths = chunkPaths(homeBody).take(192)
        var i = 0
        while (i < paths.size &&
            System.currentTimeMillis() < deadline) {
            val batch = paths.subList(
                i, minOf(i + 8, paths.size))
            val found = java.util.Collections
                .synchronizedList(mutableListOf<String>())
            val threads = batch.map { path ->
                Thread {
                    val chunk = get(
                        ORIGIN + path, "", "*/*", deadline)
                    if (chunk != null &&
                        chunk.status ==
                        HttpURLConnection.HTTP_OK) {
                        extractActionId(chunk.body)
                            ?.let { found.add(it) }
                    }
                }.apply { start() }
            }
            threads.forEach {
                try { it.join(10_000) }
                catch (_: InterruptedException) { }
            }
            found.firstOrNull()?.let { return it }
            i += 8
        }
        discoverViaSettingsLoader(cookie, homeBody, deadline)?.let { return it }
        return FALLBACK_ID
    }

    /** A fresh discovery round (homepage refetched) for the stale-id retry. */
    private fun rediscover(cookie: String, deadline: Long): String? {
        val home = get("$ORIGIN/", cookie, "text/html", deadline) ?: return null
        if (isSignedOut(home) || home.status != HttpURLConnection.HTTP_OK) return null
        for (path in homepageScriptPaths(home.body)) {
            if (System.currentTimeMillis() > deadline) break
            val chunk = get(ORIGIN + path, cookie, "*/*", deadline) ?: continue
            if (chunk.status != HttpURLConnection.HTTP_OK) continue
            extractActionId(chunk.body)?.let { return it }
        }
        return discoverViaSettingsLoader(cookie, home.body, deadline)
    }

    /**
     * CodexBar's settings-loader discovery: fetch the page's
     * chunks a few at a time until the module that preloads
     * settings turns up, read its loader's settings-chunk list,
     * and scan those chunks for the action id. Returns null
     * when the loader never turns up or no settings chunk
     * carries the id.
     */
    private fun discoverViaSettingsLoader(
        cookie: String,
        homeBody: String,
        deadline: Long,
    ): String? {
        var text = StringBuilder()
        val paths = chunkPaths(homeBody).take(96)
        for (path in paths) {
            if (System.currentTimeMillis() > deadline) return null
            val chunk = get(ORIGIN + path, cookie, "*/*", deadline) ?: continue
            if (chunk.status != HttpURLConnection.HTTP_OK) continue
            text.append('\n').append(chunk.body)
            if (text.length > MAX_BODY_BYTES) return null
            val module = MODULE_RE.find(text)?.groupValues?.getOrNull(1) ?: continue
            val loaderText = text.toString()
            val loader = loaderRegex(module).find(loaderText) ?: continue
            val settingsPaths = chunkPaths(loader.groupValues.getOrNull(1).orEmpty()).take(32)
            for (settingsPath in settingsPaths) {
                if (System.currentTimeMillis() > deadline) return null
                val settingsChunk = get(ORIGIN + settingsPath, cookie, "*/*", deadline) ?: continue
                if (settingsChunk.status != HttpURLConnection.HTTP_OK) continue
                extractActionId(settingsChunk.body)?.let { return it }
            }
            // The loader was found and its chunks scanned; the
            // id is not in them, so there is nothing more to try.
            return null
        }
        return null
    }

    /** The ldjx7 homepage-chunk list: up to 12 unique chunk paths under `/_next/static/`. */
    private fun homepageScriptPaths(html: String): List<String> {
        val out = ArrayList<String>()
        var rest = html
        while (true) {
            val idx = rest.indexOf("/_next/static/")
            if (idx < 0) break
            val sub = rest.substring(idx)
            val end = sub.indexOfFirst { it == '"' || it == '\'' }
            if (end < 0) break
            val path = sub.substring(0, end)
            if (path.endsWith(".js") && path !in out) {
                out.add(path)
                if (out.size >= 12) break
            }
            rest = sub.substring(end)
        }
        return out
    }

    /** CodexBar's chunk-path list: every static chunk path (under `static/chunks/` or `static/immutable/chunks/`, ending in `.js`), as a `/_next/...` path. */
    private fun chunkPaths(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (match in CHUNK_PATH_RE.findAll(text)) {
            out.add("/_next/" + match.value)
        }
        return out.toList()
    }

    private val CHUNK_PATH_RE =
        Regex("""static/(?:immutable/)?chunks/[\w~.-]+\.js""")

    /** The settings-preload module, `.A(<n>).then(({...Settings`. */
    private val MODULE_RE =
        Regex("""\.A\((\d+)\)\.then\(\(\{[^}]*Settings""")

    /** The loader of one module: `<n>,<fn>=>{<x>.v(<y>=>Promise.all([<chunk list>`. */
    private fun loaderRegex(module: String): Regex =
        Regex("""[,{\[]""" + module + """,\w+=>\{\w+\.v\(\w+=>Promise\.all\(\[([^\]]*)""")

    /**
     * The ldjx7 id extractor (protocol_muse.rs
     * extract_muse_sub_action_id_from_script), ported exactly:
     * find "fetchSubscriptionAction", look back 220 characters,
     * cut from the last "createServerReference", split on quotes
     * and take the first 32-64 hex part in reverse order.
     */
    fun extractActionId(js: String): String? {
        val needle = "fetchSubscriptionAction"
        val pos = js.indexOf(needle)
        if (pos < 0) return null
        val windowStart = (pos - 220).coerceAtLeast(0)
        val slice = js.substring(windowStart, pos)
        val refIdx = slice.lastIndexOf("createServerReference").coerceAtLeast(0)
        val tail = slice.substring(refIdx)
        for (part in tail.split('"').asReversed()) {
            if (part.length in 32..64 &&
                part.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            ) {
                return part
            }
        }
        return null
    }

    /** Posts the subscription action with the full header set the references use. */
    private fun postAction(cookie: String, actionId: String, deadline: Long): HttpResp? {
        if (System.currentTimeMillis() > deadline) return null
        val conn = open("$ORIGIN/", deadline) ?: return null
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("Accept", "text/x-component")
            conn.setRequestProperty("Next-Action", actionId)
            conn.setRequestProperty("Origin", ORIGIN)
            conn.setRequestProperty("Referer", "$ORIGIN/")
            // muse.ai answers 403 to server actions that do not
            // look like same-origin browser fetches (CodexBar).
            conn.setRequestProperty("Sec-Fetch-Site", "same-origin")
            conn.setRequestProperty("Sec-Fetch-Mode", "cors")
            conn.setRequestProperty("Sec-Fetch-Dest", "empty")
            conn.setRequestProperty("Content-Type", "text/plain;charset=UTF-8")
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            conn.doOutput = true
            val bodyBytes = POST_BODY.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.outputStream.use { it.write(bodyBytes) }
            return readResponse(conn)
        } catch (_: Exception) {
            return null
        } finally {
            conn.disconnect()
        }
    }

    /** One GET with the cookie, an Accept and the desktop user agent. */
    private fun get(url: String, cookie: String, accept: String, deadline: Long): HttpResp? {
        if (System.currentTimeMillis() > deadline) return null
        val conn = open(url, deadline) ?: return null
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("User-Agent", DESKTOP_UA)
            return readResponse(conn)
        } catch (_: Exception) {
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String, deadline: Long): HttpURLConnection? {
        if (System.currentTimeMillis() > deadline) return null
        return try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                val remain = (deadline -
                    System.currentTimeMillis())
                    .coerceIn(1_000L, 30_000L).toInt()
                connectTimeout = minOf(CONNECT_TIMEOUT_MS, remain)
                readTimeout = minOf(READ_TIMEOUT_MS, remain)
                instanceFollowRedirects = true
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readResponse(conn: HttpURLConnection): HttpResp {
        val status = try {
            conn.responseCode
        } catch (_: Exception) {
            0
        }
        val finalUrl = try {
            conn.url
        } catch (_: Exception) {
            URL(ORIGIN)
        }
        val stream: InputStream? = try {
            if (status in 200..299) conn.inputStream else conn.errorStream
        } catch (_: Exception) {
            null
        }
        val body = if (stream == null) {
            ""
        } else {
            try {
                readCapped(stream)
            } catch (_: Exception) {
                ""
            } finally {
                try {
                    stream.close()
                } catch (_: Exception) {
                    // Best effort.
                }
            }
        }
        return HttpResp(status, finalUrl, body)
    }

    /** Reads a body as UTF-8, stopping at the cap. */
    private fun readCapped(stream: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            val take = minOf(n, MAX_BODY_BYTES - total)
            if (take > 0) {
                out.write(buf, 0, take)
                total += take
            }
            if (total >= MAX_BODY_BYTES) break
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private data class HttpResp(val status: Int, val finalUrl: URL, val body: String)
}
