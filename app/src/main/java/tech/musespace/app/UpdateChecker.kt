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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * One-shot-per-session check for a newer MuseSpace release on
 * GitHub (v1.5.7). The dashboard kicks it off when it is created;
 * the outcome lives in this object for the rest of the process,
 * so re-entering the dashboard never checks again. The result
 * feeds two places: the slim update banner on the dashboard and
 * the latest-version line in the About dialog.
 *
 * Every failure (no network, an HTTP error, an unparseable
 * answer) is swallowed silently: no crash, no error UI, the
 * banner simply never appears and About shows no extra line.
 *
 * The repository is currently private (the owner's decision),
 * so without a token the API answers 404 and the checker stays
 * quiet; it starts working in full the moment the repository
 * goes public, with no code change. No token or secret is (or
 * may ever be) embedded in the app for this check.
 */
object UpdateChecker {

    private const val LATEST_URL =
        "https://api.github.com/repos/xsrazy/MuseSpace/releases/latest"

    /** True once a check has been kicked off in this process. */
    @Volatile
    private var started = false

    /** True once a check completed with a parseable answer. */
    @Volatile
    var checkSucceeded: Boolean = false
        private set

    /** Latest release version, display form (tag without "v"). */
    @Volatile
    var latestVersion: String? = null
        private set

    /** Release page of the latest release, for the banner tap. */
    @Volatile
    var latestUrl: String? = null
        private set

    /** Version the user dismissed the banner for, this session. */
    @Volatile
    var dismissedVersion: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Runs the check unless it already ran in this process.
     * [onDone] fires on the main thread when a result is (or
     * already was) available; on failure it may never fire, and
     * callers simply keep showing nothing.
     */
    fun checkOnce(context: Context, onDone: () -> Unit) {
        if (started) {
            if (checkSucceeded) onDone()
            return
        }
        started = true
        Thread {
            try {
                val connection =
                    URL(LATEST_URL).openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "GET"
                    connection.setRequestProperty(
                        "Accept", "application/vnd.github+json",
                    )
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                        val body = connection.inputStream
                            .bufferedReader().use { it.readText() }
                        val json = JSONObject(body)
                        val tag = json.optString("tag_name", "")
                        if (tag.isNotEmpty()) {
                            latestVersion = tag.removePrefix("v")
                            latestUrl =
                                json.optString("html_url", "").ifEmpty { null }
                            checkSucceeded = true
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                // Silent by design: no network, a private repo, a
                // proxy hiccup - the check simply has no result.
            }
            if (checkSucceeded) mainHandler.post(onDone)
        }.start()
    }

    /** True when the latest release is strictly newer than [installed]. */
    fun updateAvailable(installed: String): Boolean {
        if (!checkSucceeded) return false
        val latest = latestVersion ?: return false
        return compareVersions(latest, installed) > 0
    }

    /** Numeric dotted-version compare: 1.5.10 > 1.5.9 > 1.5. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
