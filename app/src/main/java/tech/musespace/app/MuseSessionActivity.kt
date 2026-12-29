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

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import java.io.FileOutputStream

/**
 * Base class for every account session screen. Each concrete subclass
 * (one per slot, at the bottom of this file) runs in its own process
 * with its own WebView profile, so cookies and storage of different
 * Muse accounts never mix.
 *
 * The screen is a slim charcoal top bar (active-account chip that
 * opens a bottom account-switcher panel, and a Dashboard button)
 * above a WebView that loads muse.ai.
 * Since v1.5.23 the chat view has no pull-to-refresh at all:
 * the v1.5.5 wrapper and the v1.5.22 top-only gate are gone,
 * because muse.ai scrolls its chat history inside an inner web
 * container the native gate could not see, so a downward pull
 * reloaded the page instead of scrolling. Pull-to-refresh lives
 * on the dashboard only.
 * Since v1.5.31 the quota reader ([UsageReader]) runs in this
 * screen only, and it runs on its own: the "Check quota" button
 * is gone, and the quota is detected automatically once the
 * signed-in app page has settled after login. A page that is
 * still the sign-in screen does not end the read as signed out;
 * the read simply waits for the next page load. No background
 * component reads usage anymore.
 */
abstract class MuseSessionActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SLOT_ID = "extra_slot_id"
        /** Fresh display name passed by the opener (MainActivity /
         *  account switcher). The chip prefers this over the store,
         *  because this process may hold a stale SharedPreferences
         *  cache for the slot (v1.5.33). */
        const val EXTRA_NAME = "extra_account_name"
        const val EXTRA_DRAFT = "extra_draft"
        const val EXTRA_LOGIN_KIND = "extra_login_kind"
        const val LOGIN_KIND_ADD = "ADD"
        const val LOGIN_KIND_RELOGIN = "LOGIN"
        const val HOME_URL = "https://muse.ai"
    }

    private lateinit var webView: WebView
    private lateinit var chipInitial: TextView
    private lateinit var chipName: TextView

    /** The account-switcher panel while it is on screen. */
    private var switcherDialog: Dialog? = null

    /** Slot this instance serves; resolved once in onCreate. */
    private lateinit var slotId: String

    /**
     * The automatic quota reader for this session (v1.5.31). It
     * runs only in here, on its own: whenever the session's page
     * finishes loading and no read has completed yet - so a
     * fresh login is detected once the signed-in app page
     * settles, with no button to tap. A read that ends on the
     * sign-in screen defers (see [UsageReader]) and the next
     * page load tries again. Nothing outside this screen can
     * start it.
     */
    private var loginKind = ""
    private var loginCandidate: String? = null
    private var loginSubmitAt = 0L
    private var loginObservedSignedOut = false
    private var loginProofDone = false
    private var loginDeadlineAt = 0L
    private var loginNextPollDelayMs = 2_500L
    private var loginPolling = false
    private var sessionDetectDone = false
    private var sessionDetectAttempts = 0
    private var sessionDetectStartedAt = 0L
    private var sessionLoginProbes = 0
    private var sessionAuthStarted = false
    private var sessionSawLoginForm = false
    private var loginCheckInFlight = false
    private val loginHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val loginPollRunnable = object : Runnable {
        override fun run() { pollLoginProof() }
    }

    /**
     * Auto Approve (build 50): watches this session's WebView
     * for real Muse permission prompts and clicks only a safe
     * approve button when the global + per-agent toggles and
     * scope allow it. Manual categories always stay with the
     * user. Permission prompts stay manual.
     */


    /** True while this session is on screen; suppresses notifications. */
    @Volatile
    private var inForeground = false

    private var fileCallback: ValueCallback<Array<Uri>>? = null

    /** A download waiting for the Android 9 storage permission. */
    private var pendingLegacyDownload: (() -> Unit)? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileCallback ?: return@registerForActivityResult
            fileCallback = null
            val data = result.data
            val uris: Array<Uri>? = when {
                result.resultCode != RESULT_OK -> null
                data?.clipData != null -> {
                    val clip = data.clipData!!
                    Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
            callback.onReceiveValue(uris)
        }

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingLegacyDownload
            pendingLegacyDownload = null
            if (granted) {
                pending?.invoke()
            } else {
                toast(Strings.of(this).toastStorageDenied)
            }
        }

    /** A WebView mic/camera request waiting on a runtime permission. */
    private var pendingWebPermission: PermissionRequest? = null
    private var pendingWebResources: Array<String> = emptyArray()

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            val request = pendingWebPermission ?: return@registerForActivityResult
            pendingWebPermission = null
            val granted = pendingWebResources.filter { resource ->
                when (resource) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        hasPermission(Manifest.permission.RECORD_AUDIO)
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        hasPermission(Manifest.permission.CAMERA)
                    else -> false
                }
            }
            if (granted.isEmpty()) {
                request.deny()
            } else {
                request.grant(granted.toTypedArray())
            }
        }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge with insets, like the dashboard: the charcoal
        // bar starts below the status bar instead of under it.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Dark status bar icons in light mode (v1.5.26), same
        // rule as the dashboard. This screen has no palette
        // field of its own, so the night mode is read straight
        // off a fresh palette.
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !Palette.of(this).night

        slotId = intent.getStringExtra(EXTRA_SLOT_ID)
            ?: AccountRegistry.slotForActivity(javaClass)?.id
            ?: AccountRegistry.slots.first().id
        loginKind = intent.getStringExtra(EXTRA_LOGIN_KIND).orEmpty()
        restoreLoginTransaction()

        buildUi()
        configureWebView()
        webView.loadUrl(HOME_URL)
    }

    /**
     * The dashboard (and the account switcher) reopen this screen
     * with FLAG_ACTIVITY_REORDER_TO_FRONT, so an existing instance
     * comes back instead of a new one. Without this override the
     * instance kept serving its old slot with its old page: after a
     * card was deleted and a new card reused the same slot, the
     * session still showed the deleted account's name and page
     * (v1.5.33). Now every reopen refreshes the account from the
     * new intent and loads the Muse home page fresh - the sign-in
     * page for a fresh account, the chat home for a signed-in one.
     * Only the page resource cache is cleared; cookies (the login
     * session) are untouched, so a signed-in account stays signed in.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newSlot = intent.getStringExtra(EXTRA_SLOT_ID)
            ?: AccountRegistry.slotForActivity(javaClass)?.id
            ?: return
        slotId = newSlot
        sessionDetectDone = false
        sessionDetectAttempts = 0
        sessionDetectStartedAt = 0L
        sessionLoginProbes = 0
        sessionAuthStarted = false
        sessionSawLoginForm = false
        loginKind = intent.getStringExtra(EXTRA_LOGIN_KIND).orEmpty()
        // Build 87: onNewIntent tidak menghapus transaksi login
        // yang sedang berjalan; transaksi persisten dimuat lagi.
        clearLoginTransactionMemory()
        restoreLoginTransaction()
        refreshChip()
        if (::webView.isInitialized) {
            webView.clearCache(true)
            webView.loadUrl(HOME_URL)
        }
    }

    /**
     * Display name for the top-bar chip: the name the opener passed
     * in the intent first, the store only as a fallback. This
     * process may hold a stale SharedPreferences cache for the
     * slot, so the store alone can still read the deleted
     * account's name (v1.5.33).
     */
    private fun currentDisplayName(): String =
        intent?.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() }
            ?: AccountStore.nameOf(this, slotId)
            ?: "Muse"

    /** Applies [currentDisplayName] to the top-bar chip. */
    private fun refreshChip() {
        val name = currentDisplayName()
        chipName.text = name
        chipInitial.text = name.trim().firstOrNull()?.uppercase() ?: "?"
        chipInitial.background = AccountColors.circle(AccountColors.forSlot(slotId))
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        // The account may have been deleted from the dashboard while
        // this session was open; if so there is nothing to show.
        if (AccountStore.nameOf(this, slotId) == null) {
            finish()
            return
        }
        // The account may have been put to sleep from the dashboard
        // while this session sat in the background (v1.5.8): sleep
        // closes the session, and this resume is where a session in
        // another process can learn about it and finish itself.
        // (Opening an account from the dashboard wakes it first, so
        // a session the user asked for never lands here asleep.)
        if (AccountMetaStore.get(this, slotId).sleeping) {
            if (loginKind == LOGIN_KIND_RELOGIN ||
                loginKind == LOGIN_KIND_ADD
            ) {
                // Login ulang eksplisit membangunkan akun tidur,
                // bukan mental balik ke dashboard.
                AccountMetaStore.update(this, slotId) {
                    it.copy(sleeping = false)
                }
            } else {
                finish()
                return
            }
        }
        restoreLoginTransaction()
        refreshChip()
        webView.onResume()
        // A prompt may already be waiting, and toggles may have
        // changed while this session was in the background.
    }

    override fun onPause() {
        inForeground = false
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        // Transaksi persisten sengaja tidak dihapus: proses
        // slot bisa mati saat user mengambil kode OTP di app
        // lain, dan login suksesnya tetap harus terdeteksi.
        clearLoginTransactionMemory()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------ login proof

    private fun clearLoginTransactionMemory() {
        loginHandler.removeCallbacks(loginPollRunnable)
        loginCandidate = null
        loginSubmitAt = 0L
        loginDeadlineAt = 0L
        loginObservedSignedOut = false
        loginProofDone = false
        loginPolling = false
        loginCheckInFlight = false
    }

    private fun clearLoginTransaction() {
        clearLoginTransactionMemory()
        try { LoginTransactionStore.clear(this, slotId) } catch (_: Exception) { }
    }

    private fun persistLoginTransaction() {
        if (loginSubmitAt == 0L) return
        LoginTransactionStore.save(
            this, slotId,
            LoginTransactionStore.Transaction(
                candidate = loginCandidate,
                kind = loginKind,
                submitAt = loginSubmitAt,
                deadlineAt = loginDeadlineAt,
                observedSignedOut = loginObservedSignedOut,
            ),
        )
    }

    /** Muat transaksi persisten yang belum kedaluwarsa dan
     *  lanjutkan poll-nya (proses baru / onNewIntent / resume). */
    private fun restoreLoginTransaction() {
        if (loginSubmitAt != 0L && !loginProofDone) return
        val tx = try {
            LoginTransactionStore.load(this, slotId)
        } catch (_: Exception) {
            null
        } ?: return
        loginCandidate = tx.candidate
        if (loginKind.isBlank()) loginKind = tx.kind
        loginSubmitAt = tx.submitAt
        loginDeadlineAt = tx.deadlineAt
        loginObservedSignedOut = tx.observedSignedOut
        loginProofDone = false
        if (!loginPolling) {
            loginPolling = true
            loginHandler.removeCallbacks(loginPollRunnable)
            loginHandler.postDelayed(loginPollRunnable, 1_200L)
        }
    }

    private fun loginHostAllowed(url: String? = null): Boolean {
        val host = try {
            Uri.parse(url ?: webView.url ?: "").host ?: ""
        } catch (_: Exception) {
            ""
        }
        return host == "muse.ai" || host == "auth.muse.ai"
    }

    private fun beginLoginTransaction(candidate: String?) {
        if (!loginHostAllowed()) return
        // Submit/started baru selalu transaksi baru: proofDone
        // login sebelumnya tidak mengunci login berikutnya di
        // instance yang sama (logout lalu login lagi).
        if (loginProofDone) {
            loginProofDone = false
            loginObservedSignedOut = false
            loginSubmitAt = 0L
        }
        if (candidate != null) {
            loginCandidate = RefreshLogic.cleanEmail(candidate)
        }
        val now = System.currentTimeMillis()
        if (loginSubmitAt == 0L) loginSubmitAt = now
        // Jendela diperpanjang tiap started/candidate, termasuk
        // langkah verify OTP dan OAuth, bukan cuma email step.
        loginDeadlineAt = now + LoginTransactionStore.WINDOW_MS
        persistLoginTransaction()
        if (!loginPolling) {
            loginPolling = true
            loginHandler.removeCallbacks(loginPollRunnable)
            loginHandler.postDelayed(loginPollRunnable, 1_200L)
        }
    }

    private inner class LoginBridge {
        @JavascriptInterface
        fun candidate(email: String?, kind: String?) {
            runOnUiThread { beginLoginTransaction(email) }
        }

        @JavascriptInterface
        fun started(kind: String?) {
            runOnUiThread {
                if (kind == "oauth") loginCandidate = null
                beginLoginTransaction(null)
            }
        }
    }

    private fun pollLoginProof() {
        if (loginProofDone || loginSubmitAt == 0L) {
            loginPolling = false
            return
        }
        if (System.currentTimeMillis() > loginDeadlineAt) {
            clearLoginTransaction()
            return
        }
        if (!loginCheckInFlight) {
            loginCheckInFlight = true
            val submitAt = loginSubmitAt
            val candidate = loginCandidate
            val kind = loginKind
            HttpUsageReader.checkAuth(this) { proof ->
                loginCheckInFlight = false
                if (loginProofDone || loginSubmitAt != submitAt) {
                    return@checkAuth
                }
                loginNextPollDelayMs = when {
                    proof.retryAfterMs > 0L ->
                        proof.retryAfterMs.coerceIn(2_500L, 30_000L)
                    proof.http == 429 || proof.http == 403 -> 10_000L
                    else -> 2_500L
                }
                if (!proof.signedIn) {
                    // Hanya signed-out eksplisit yang dihitung
                    // transisi; 403/429/timeout ambigu tidak.
                    if (proof.definitiveSignedOut) {
                        loginObservedSignedOut = true
                        persistLoginTransaction()
                    }
                } else {
                    // Build 87: gerbang LOGIN disamakan ADD.
                    // Transaksi hanya mulai dari submit user di
                    // slot ini dan signedIn menuntut bukti
                    // positif server, jadi login cepat yang
                    // selesai sebelum poll pertama tetap sah
                    // tanpa bergantung creation_utc cookie.
                    loginProofDone = true
                    loginPolling = false
                    loginHandler.removeCallbacks(loginPollRunnable)
                    val meta = AccountMetaStore.get(this, slotId)
                    val viewerMatchesStored =
                        LoginIdentityStore.viewerMatchesStored(
                            this, slotId, proof.viewerId,
                        )
                    val knownEmail = RefreshLogic.cleanEmail(meta.email)
                    val seenEmail = RefreshLogic.cleanEmail(
                        candidate ?: proof.email)
                    val emailMismatch = knownEmail != null &&
                        seenEmail != null && knownEmail != seenEmail
                    if (!viewerMatchesStored || emailMismatch) {
                        // Login akun yang salah di slot ini:
                        // jangan Aktif-kan akun yang salah,
                        // jangan simpan email/viewer-nya.
                        clearLoginTransaction()
                        return@checkAuth
                    }
                    LoginIdentityStore.markLoginProven(this, slotId)
                    // snapshot statistik dari bacaan
                    // login terbukti ini juga, tidak menunggu
                    // refresh sesudahnya.
                    val loginReading = proof.reading
                    loginReading?.tokensLeft?.let { tokens ->
                        try {
                            UsageHistoryStore.recordReading(
                                this, slotId, tokens,
                                loginReading.topupBalance,
                                loginReading.topupTotal)
                        } catch (_: Exception) {
                        }
                    }
                    val decision = RefreshLogic.emailDecision(
                        candidate = candidate ?: proof.email,
                        loginProven = true,
                        slotMatches =
                            AccountStore.nameOf(this, slotId) != null,
                        profileMatches = true,
                        freshLoginProof = true,
                        viewerId = proof.viewerId,
                        viewerMatchesStored = viewerMatchesStored,
                    )
                    if (decision.save) {
                        LoginIdentityStore.saveProvenEmail(
                            this, slotId, decision.reason, proof.viewerId,
                        )
                    } else if (!proof.viewerId.isNullOrBlank()) {
                        LoginIdentityStore.bindViewerOnly(
                            this, slotId, proof.viewerId,
                        )
                    }
                    loginCandidate = null
                    clearLoginTransaction()
                    // loginProofDone tetap true di memori sampai
                    // submit berikutnya / halaman sign-in tampil
                    // lagi; clear di atas meresetnya, jadi set
                    // ulang sebagai penanda sesi ini.
                    loginProofDone = true
                    val queued = RefreshCoordinator.requestRefresh(
                        this,
                        if (kind == LOGIN_KIND_ADD) {
                            RefreshLogic.Trigger.ADD
                        } else {
                            RefreshLogic.Trigger.LOGIN
                        },
                        targetSlots = listOf(slotId),
                    )
                    if (!queued) {
                        loginHandler.postDelayed({
                            RefreshCoordinator.requestRefresh(
                                this, RefreshLogic.Trigger.LOGIN,
                                targetSlots = listOf(slotId),
                            )
                        }, 5_000L)
                    }
                    return@checkAuth
                }
                if (loginPolling && !loginProofDone) {
                    loginHandler.removeCallbacks(loginPollRunnable)
                    loginHandler.postDelayed(
                        loginPollRunnable, loginNextPollDelayMs)
                }
            }
        } else {
            loginHandler.removeCallbacks(loginPollRunnable)
            loginHandler.postDelayed(loginPollRunnable, 2_500L)
        }
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        // v1.5.27: the two pills on the top bar (Check Quota and
        // Dashboard) follow the picked accent, so the palette is
        // read once here instead of hardcoding their colours.
        val palette = Palette.of(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 20, 23))
        }

        // Slim charcoal bar: the active-account chip on the left (tap
        // it to switch accounts from a bottom panel, never a tab bar)
        // and the way back to the dashboard on the right.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(23, 25, 29))
            setPadding(dp(10), dp(7), dp(8), dp(7))
        }

        val startName = currentDisplayName()
        val chip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.rgb(35, 38, 44))
            }
            setPadding(dp(5), 0, dp(14), 0)
            isBaselineAligned = false
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                0, dp(48), 1f,
            ).apply { rightMargin = dp(8) }
            isClickable = true
            isFocusable = true
            setOnClickListener { showAccountSwitcher() }
        }
        chipInitial = TextView(this).apply {
            text = startName.trim().firstOrNull()?.uppercase() ?: "?"
            textSize = 12f
            typeface = Fonts.bold(this@MuseSessionActivity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = AccountColors.circle(AccountColors.forSlot(slotId))
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
        }
        chip.addView(chipInitial)
        chipName = TextView(this).apply {
            text = startName
            textSize = 16f
            typeface = Fonts.semiBold(this@MuseSessionActivity)
            setTextColor(Color.rgb(242, 243, 245))
            setPadding(dp(8), 0, 0, 0)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(240)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        chip.addView(chipName)
        bar.addView(chip)

        val dashboardButton = TextView(this).apply {
            text = Strings.of(this@MuseSessionActivity).dashboardButton
            textSize = 16f
            typeface = Fonts.semiBold(this@MuseSessionActivity)
            // v1.5.27: the button follows the picked accent
            // instead of the hardcoded blue it used to carry.
            setTextColor(palette.accentLight)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(
                    Color.argb(
                        0x29,
                        Color.red(palette.accent),
                        Color.green(palette.accent),
                        Color.blue(palette.accent),
                    ),
                )
            }
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setOnClickListener { goToDashboard() }
        }
        bar.addView(dashboardButton)
        root.addView(bar)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        // v1.5.23: no pull-to-refresh in the chat view. The
        // v1.5.5 refresh wrapper and the v1.5.22 top-only gate
        // are removed: muse.ai scrolls its chat history inside
        // an inner web container, so the native gate could not
        // see it and a downward pull reloaded the page instead
        // of scrolling. Pull-to-refresh lives on the dashboard
        // only.
        root.addView(webView)

        // One inset pass on the root only (build 87): bars
        // plus max(nav, IME) at the bottom from the Palette
        // helper. No second IME padding anywhere in this
        // screen, so keyboard space is never counted twice.
        Ui.applySystemBarInsets(root)
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun goToDashboard() {
        val intent = Intent(this, FinalUiActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    /**
     * Account switcher as a bottom-anchored panel (deliberately not a
     * tab bar): lists every account with its initial circle; tapping
     * one brings that account's session to the front. The active
     * account is marked and tapping it does nothing.
     */
    private fun showAccountSwitcher() {
        // Navigation-bar inset, applied once as extra bottom
        // padding of the sheet (build 87); the dialog window
        // itself is not inset again.
        val navBottomPx = window.decorView.rootWindowInsets?.let {
            androidx.core.view.WindowInsetsCompat
                .toWindowInsetsCompat(it)
                .getInsets(
                    androidx.core.view.WindowInsetsCompat.Type
                        .navigationBars(),
                ).bottom
        } ?: 0
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(26).toFloat(), dp(26).toFloat(),
                    dp(26).toFloat(), dp(26).toFloat(),
                    0f, 0f, 0f, 0f,
                )
                setColor(Color.rgb(23, 25, 29))
            }
            setPadding(dp(18), dp(14), dp(18), dp(18) + navBottomPx)
        }
        val heading = TextView(this).apply {
            text = Strings.of(this@MuseSessionActivity).switchAccount
            textSize = 24f
            typeface = Fonts.bold(this@MuseSessionActivity)
            setTextColor(Color.rgb(242, 243, 245))
            setPadding(0, 0, 0, dp(6))
        }
        container.addView(heading)

        AccountStore.load(this).forEach { (otherSlotId, otherName) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), 0, dp(2), 0)
                isBaselineAligned = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
                isClickable = true
                isFocusable = true
            }
            val initial = TextView(this).apply {
                text = otherName.trim().firstOrNull()?.uppercase() ?: "?"
                textSize = 16f
                typeface = Fonts.bold(this@MuseSessionActivity)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = AccountColors.circle(AccountColors.forSlot(otherSlotId))
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            }
            row.addView(initial)
            val label = TextView(this).apply {
                text = otherName
                textSize = 16f
                typeface = Fonts.regular(this@MuseSessionActivity)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.rgb(242, 243, 245))
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            }
            row.addView(label)
            if (otherSlotId == slotId) {
                val active = TextView(this).apply {
                    text = Strings.of(this@MuseSessionActivity).active
                    textSize = 12f
                    typeface = Fonts.bold(this@MuseSessionActivity)
                    setTextColor(Color.rgb(0x5E, 0xA9, 0xFF))
                }
                row.addView(active)
            }
            row.setOnClickListener {
                switcherDialog?.dismiss()
                if (otherSlotId != slotId) openOtherSession(otherSlotId)
            }
            container.addView(row)
        }

        val scroll = ScrollView(this).apply { addView(container) }
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(scroll)
        switcherDialog = dialog
        dialog.setOnDismissListener { switcherDialog = null }
        dialog.show()
        dialog.window?.apply {
            setGravity(Gravity.BOTTOM)
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundDrawableResource(android.R.color.transparent)
        }
    }

    private fun openOtherSession(otherSlotId: String) {
        val slot = AccountRegistry.slotById(otherSlotId) ?: return
        val intent = Intent(this, slot.activity).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(EXTRA_SLOT_ID, otherSlotId)
            // Fresh display name for the session chip (v1.5.33).
            putExtra(EXTRA_NAME, AccountStore.nameOf(this@MuseSessionActivity, otherSlotId))
            // Pintu switcher ke akun Perlu login adalah login
            // ulang yang sama: bawa kind LOGIN.
            if (AccountMetaStore.statusOf(
                    this@MuseSessionActivity, otherSlotId,
                ) == AccountStatus.NOT_LOGGED_IN
            ) {
                putExtra(EXTRA_LOGIN_KIND, LOGIN_KIND_RELOGIN)
            }
        }
        startActivity(intent)
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
    }

    /** Probe DOM sesi pola muse-deck sessionStatusForPage
     *  + ldjx7 IDENTITY_PROBE: form login (password, atau
     *  email+aksi sign-in) vs composer chat. Composer =
     *  hidup, kalahkan stempel mati lama dan bersihkan.
     *  Login harus 2 probe berurutan (ldjx7 watcher)
     *  sebelum stempel mati, dan tidak menimpa bukti
     *  hidup sesudah deteksi mulai. Lemah = tidak menimpa. */
    private fun probeSessionDom(view: WebView?) {
        if (sessionDetectDone || view == null) return
        if (!loginHostAllowed(view.url)) return
        sessionDetectAttempts++
        view.evaluateJavascript(
            "(function(){var t=document.body?" +
            "document.body.innerText:'';" +
            "var email=!!document.querySelector(" +
            "'input[type=email],input[type=tel]," +
            "input[autocomplete=username]," +
            "input[name*=email i],input[placeholder*=email i]," +
            "input[placeholder*=mobile i]');" +
            "var pw=!!document.querySelector(" +
            "'input[type=password]');" +
            "var signin=/log in or create an account/i.test(t)" +
            "||/login atau buat akun/i.test(t)" +
            "||/nomor ponsel atau email/i.test(t)" +
            "||/continue with google/i.test(t);" +
            "var login=pw||(email&&signin);" +
            "var shell=!!document.querySelector(" +
            "'textarea,[contenteditable=true]');" +
            "var chatPath=/^\\/(chat|chats|c)(\\/|$)/" +
            ".test(location.pathname);" +
            "return login?'login':" +
            "((shell||chatPath)?'chat':'?');})()") { r ->
            if (sessionDetectDone) return@evaluateJavascript
            when (r) {
                "\"chat\"" -> {
                    sessionDetectDone = true
                    AccountMetaStore.update(this, slotId) {
                        it.copy(sessionEnded = false,
                            sessionEndedAt = 0L,
                            sessionVerifiedAt =
                                System.currentTimeMillis(),
                            sessionConfirmed = true)
                    }
                    // Login sukses terbukti composer sesudah
                    // form login / pintu LOGIN-ADD: refresh
                    // akun itu saja untuk token/reset nyata
                    // (aturan user), bukan refresh buka app.
                    if (sessionSawLoginForm ||
                        loginKind.isNotBlank()) {
                        RefreshCoordinator.requestRefresh(
                            this,
                            if (loginKind ==
                                LOGIN_KIND_ADD)
                                RefreshLogic.Trigger.ADD
                            else RefreshLogic.Trigger.LOGIN,
                            targetSlots = listOf(slotId))
                    }
                }
                "\"login\"" -> {
                    sessionSawLoginForm = true
                    sessionLoginProbes++
                    val meta = AccountMetaStore.get(this, slotId)
                    if (sessionLoginProbes >= 2 &&
                        meta.sessionVerifiedAt <
                        sessionDetectStartedAt &&
                        loginSubmitAt == 0L) {
                        sessionDetectDone = true
                        AccountMetaStore.update(this, slotId) {
                            it.copy(sessionEnded = true,
                                sessionEndedAt =
                                    System.currentTimeMillis())
                        }
                    }
                }
                else -> sessionLoginProbes = 0
            }
        }
    }

    // -------------------------------------------------------------- WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
        }

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(FileBridge(), "MuseFileBridge")
        webView.addJavascriptInterface(NotifyBridge(), "MuseNotifyBridge")
        webView.addJavascriptInterface(LoginBridge(), "MuseLoginBridge")
        webView.addJavascriptInterface(
            AutoApproveBridge(), "MuseAutoApproveBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.evaluateJavascript(Scripts.BLOB_DOWNLOAD_JS, null)
                view?.evaluateJavascript(Scripts.REPLY_WATCH_JS, null)
                // Auto-approve scan hanya bila akun ini
                // menyalakannya sendiri (default mati) dan
                // host muse.ai. Trust list tidak masuk halaman.
                try {
                    val host = android.net.Uri.parse(url ?: "").host
                        ?.lowercase() ?: ""
                    if ((host == "muse.ai" ||
                            host.endsWith(".muse.ai")) &&
                        AutoApprove.config(
                            this@MuseSessionActivity, slotId).enabled &&
                        !AccountMetaStore.get(
                            this@MuseSessionActivity, slotId).sleeping) {
                        view?.evaluateJavascript(
                            AutoApprove.SCAN_JS, null)
                    }
                } catch (_: Exception) {
                }
                injectDraft(view)
                // The quota reader lives in this session (v1.5.31):
                // feed it page loads, and start its automatic
                // check on any finished load while no check has
                // completed yet - so a login that lands on the
                // app page is detected without any tap, and a
                // load that still shows the sign-in screen
                // simply waits for the next one.
                // Normal session open never refreshes. The
                // capture script only arms a login transaction
                // when the user submits/continues sign-in.
                if (loginHostAllowed(url)) {
                    view?.evaluateJavascript(LoginCaptureScript.JS, null)
                }
                // Build 98 akar false Mati tes HP 97: akun
                // berlabel Mati dibuka lewat pintu LOGIN
                // (FinalUi openSession + switcher), deteksi
                // lama hanya jalan loginKind kosong, jadi
                // chat hidup tidak pernah menyembuhkan.
                // Sekarang deteksi jalan SEMUA pintu buka.
                // Pola muse-deck probe DOM + ldjx7:
                // composer/chat = bukti hidup kalahkan
                // stempel mati lama; form login harus
                // stabil 2 probe; auth/check ok kalahkan
                // DOM login; bukti lemah tidak menimpa.
                if (!sessionDetectDone && loginHostAllowed(url)) {
                    if (sessionDetectStartedAt == 0L) {
                        sessionDetectStartedAt =
                            System.currentTimeMillis()
                    }
                    probeSessionDom(view)
                    // Probe ulang SPA render belakangan
                    // (muse-deck 2,5 dtk dan 6 dtk).
                    loginHandler.postDelayed(
                        { probeSessionDom(view) }, 2_500L)
                    loginHandler.postDelayed(
                        { probeSessionDom(view) }, 6_000L)
                    if (!sessionAuthStarted) {
                        sessionAuthStarted = true
                        HttpUsageReader.checkAuth(
                            this@MuseSessionActivity) { proof ->
                            if (sessionDetectDone) {
                                return@checkAuth
                            }
                            when {
                                proof.signedIn -> {
                                    sessionDetectDone = true
                                    val reading = proof.reading
                                    AccountMetaStore.update(
                                        this@MuseSessionActivity,
                                        slotId) {
                                        it.copy(
                                            sessionEnded = false,
                                            sessionEndedAt = 0L,
                                            sessionVerifiedAt =
                                                System
                                                    .currentTimeMillis(),
                                            sessionConfirmed = true,
                                            tokensLeft =
                                                reading?.tokensLeft
                                                    ?: it.tokensLeft,
                                            tokensLeftRaw =
                                                reading
                                                    ?.tokensLeftRaw
                                                    ?: it
                                                        .tokensLeftRaw,
                                            weeklyReset =
                                                reading?.weeklyReset
                                                    ?: it.weeklyReset,
                                            planName =
                                                reading?.planName
                                                    ?: it.planName,
                                            usage =
                                                reading
                                                    ?.remainingPct
                                                    ?: it.usage,
                                            usageUsedPct =
                                                reading?.usedPct
                                                    ?: it
                                                        .usageUsedPct,
                                            usageReadAt =
                                                if (reading
                                                        ?.tokensLeft
                                                        != null ||
                                                    reading
                                                        ?.remainingPct
                                                        != null)
                                                    System
                                                        .currentTimeMillis()
                                                else it.usageReadAt,
                                            lastCheckAt =
                                                if (reading
                                                        ?.tokensLeft
                                                        != null ||
                                                    reading
                                                        ?.remainingPct
                                                        != null)
                                                    System
                                                        .currentTimeMillis()
                                                else it.lastCheckAt)
                                    }
                                    // jalur login juga
                                    // mencatat snapshot statistik
                                    // sesudah meta ditulis, sama
                                    // seperti jalur refresh.
                                    if (reading?.tokensLeft != null) {
                                        try {
                                            UsageHistoryStore
                                                .recordReading(
                                                    this@MuseSessionActivity,
                                                    slotId,
                                                    reading.tokensLeft,
                                                    reading.topupBalance,
                                                    reading.topupTotal)
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                                proof.definitiveSignedOut -> {
                                    // Auth mati terkonfirmasi
                                    // dua kali di reader; tetap
                                    // jangan timpa bukti hidup
                                    // yang mendarat sesudah
                                    // deteksi mulai (composer).
                                    val meta = AccountMetaStore
                                        .get(
                                            this@MuseSessionActivity,
                                            slotId)
                                    if (meta.sessionVerifiedAt <
                                        sessionDetectStartedAt) {
                                        sessionDetectDone = true
                                        AccountMetaStore.update(
                                            this@MuseSessionActivity,
                                            slotId) {
                                            it.copy(
                                                sessionEnded = true,
                                                sessionEndedAt =
                                                    System
                                                        .currentTimeMillis())
                                        }
                                    }
                                }
                                else -> {
                                    // Ambigu: DOM probe yang
                                    // menentukan, status lama
                                    // dipertahankan.
                                }
                            }
                        }
                    }
                }
                val finishedUrl = (url ?: "").lowercase()
                if (loginProofDone &&
                    (finishedUrl.contains("auth.muse.ai") ||
                        finishedUrl.contains("/login") ||
                        finishedUrl.contains("sign-in") ||
                        finishedUrl.contains("signin"))
                ) {
                    loginProofDone = false
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                val intent = try {
                    fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                } catch (_: Exception) {
                    fileCallback = null
                    return false
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileCallback?.onReceiveValue(null)
                    fileCallback = null
                    false
                }
            }

            /**
             * muse.ai asks for the microphone and/or camera through
             * getUserMedia (voice mode, camera attachments). Access is
             * granted only to the muse.ai origin, and only once the app
             * itself holds the matching Android runtime permission;
             * when it does not, the user is asked on the spot and the
             * web request is answered from the permission result.
             */
            override fun onPermissionRequest(request: PermissionRequest) {
                val host = request.origin?.host ?: ""
                if (host != "muse.ai" && !host.endsWith(".muse.ai")) {
                    request.deny()
                    return
                }
                val wanted = request.resources.filter {
                    it == PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                        it == PermissionRequest.RESOURCE_VIDEO_CAPTURE
                }
                if (wanted.isEmpty()) {
                    request.deny()
                    return
                }
                val missing = mutableListOf<String>()
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in wanted &&
                    !hasPermission(Manifest.permission.RECORD_AUDIO)
                ) {
                    missing += Manifest.permission.RECORD_AUDIO
                }
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in wanted &&
                    !hasPermission(Manifest.permission.CAMERA)
                ) {
                    missing += Manifest.permission.CAMERA
                }
                if (missing.isEmpty()) {
                    request.grant(wanted.toTypedArray())
                } else {
                    pendingWebPermission?.deny()
                    pendingWebPermission = request
                    pendingWebResources = wanted.toTypedArray()
                    mediaPermissionLauncher.launch(missing.toTypedArray())
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermission === request) {
                    pendingWebPermission = null
                }
            }
        }

        // Build 74: kait identity document-start sebelum
        // halaman dimuat, pola ldjx7. Dipasang sesudah
        // webViewClient supaya cadangan onPageStarted
        // membungkus client yang asli.
        UsageReader.installIdentityHook(webView)

        webView.setDownloadListener(
            DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                if (url.startsWith("blob:", ignoreCase = true)) {
                    // Blob downloads are intercepted by the injected
                    // script before they reach this listener; if one
                    // still lands here it cannot be fetched by
                    // DownloadManager.
                    toast(Strings.of(this).toastDownloadUnsupported)
                } else {
                    startSystemDownload(url, userAgent, contentDisposition, mimeType)
                }
            },
        )
    }

    // ------------------------------------------------------------- downloads

    /** Hands a normal http(s) download to the system DownloadManager. */
    private fun startSystemDownload(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setMimeType(mimeType)
            addRequestHeader("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.let {
                addRequestHeader("Cookie", it)
            }
            setTitle(filename)
            setDescription(Strings.of(this@MuseSessionActivity).downloadDescription)
            setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
            )
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            !hasStoragePermission()
        ) {
            pendingLegacyDownload = { enqueueDownload(request, filename) }
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        enqueueDownload(request, filename)
    }

    private fun enqueueDownload(request: DownloadManager.Request, filename: String) {
        try {
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            toast(Strings.of(this).downloadStarted(filename))
        } catch (_: Exception) {
            toast(Strings.of(this).toastDownloadStartFailed)
        }
    }

    /** Saves bytes handed over by the blob bridge into Downloads. */
    private fun saveToDownloads(bytes: ByteArray, filename: String, mimeType: String): Boolean {
        val name = sanitizeFilename(filename, mimeType)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
                ) ?: return false
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                true
            } else {
                if (!hasStoragePermission()) return false
                val dir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS,
                )
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, name)).use { it.write(bytes) }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun hasStoragePermission(): Boolean =
        hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(
            this, permission,
        ) == PackageManager.PERMISSION_GRANTED

    private fun sanitizeFilename(raw: String, mimeType: String): String {
        var name = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        if (name.isBlank()) name = "muse-download"
        if (!name.contains('.')) {
            val ext = when (mimeType) {
                "image/png" -> ".png"
                "image/jpeg" -> ".jpg"
                "application/pdf" -> ".pdf"
                "text/plain" -> ".txt"
                else -> ".bin"
            }
            name += ext
        }
        return name.replace(Regex("[^A-Za-z0-9._() -]"), "_")
    }

    // --------------------------------------------------------------- bridges

    /**
     * Receives file contents from the injected blob-download script.
     * Methods run on a background thread; UI feedback hops to the
     * main thread.
     */
    private inner class FileBridge {
        @JavascriptInterface
        fun saveBlob(base64: String, filename: String, mimeType: String) {
            val ok = try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                saveToDownloads(bytes, filename, mimeType)
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                toast(if (ok) Strings.of(this@MuseSessionActivity).downloadFinished(filename) else Strings.of(this@MuseSessionActivity).downloadFailed(filename))
            }
        }

        @JavascriptInterface
        fun onError(message: String) {
            runOnUiThread { toast(Strings.of(this@MuseSessionActivity).toastDownloadFailed) }
        }
    }

    /** Called by the reply-watch script when a reply stops streaming. */
    /** Laporan kartu auto-approve dari halaman akun ini.
     *  Akun terikat slot activity, bukan payload. Payload
     *  dibatasi, keputusan trust native, klik sekali. */
    private inner class AutoApproveBridge {
        @JavascriptInterface
        fun report(payload: String?) {
            try {
                val raw = payload ?: return
                if (raw.length > 4096) return
                val o = org.json.JSONObject(raw)
                val fp = o.optString("fp").take(64)
                if (fp.isBlank()) return
                val app = applicationContext
                if (o.optBoolean("clicked")) {
                    AutoApprove.log(app, slotId,
                        "klik $fp ${System.currentTimeMillis()}")
                    AutoApprove.removePending(app, slotId, fp)
                    return
                }
                val cfg = AutoApprove.config(app, slotId)
                if (!cfg.enabled) return
                if (AccountMetaStore.get(app, slotId).sleeping)
                    return
                val host = android.net.Uri.parse(
                    webView.url ?: "").host?.lowercase() ?: ""
                if (host != "muse.ai" &&
                    !host.endsWith(".muse.ai")) return
                val summary = o.optString("summary").take(1000)
                val site = AutoApprove.exactHost(
                    o.optString("site"))
                when (AutoApprove.decide(cfg, summary, site)) {
                    AutoApprove.Decision.CLICK -> {
                        runOnUiThread {
                            webView.evaluateJavascript(
                                AutoApprove.clickJs(
                                    fp, summary.take(120),
                                    cfg.unlockedCategories), null)
                        }
                    }
                    AutoApprove.Decision.LOCKED -> {
                        AutoApprove.log(app, slotId,
                            "manual $site " +
                            AutoApprove.detectedCategories(summary)
                                .joinToString(",") + " " +
                            System.currentTimeMillis())
                        AutoApprove.addPending(app, slotId,
                            AutoApprove.Pending(fp, site,
                                "manual", summary,
                                System.currentTimeMillis(), true))
                    }
                    AutoApprove.Decision.PENDING -> {
                        AutoApprove.log(app, slotId,
                            "pending $site " +
                            System.currentTimeMillis())
                        AutoApprove.addPending(app, slotId,
                            AutoApprove.Pending(fp, site,
                                AutoApprove.category(summary, site),
                                summary,
                                System.currentTimeMillis(), false))
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private inner class NotifyBridge {
        @JavascriptInterface
        fun onReplyFinished() {
            if (inForeground) return
            // Settings toggle: "Notif jawaban selesai".
            if (!SettingsPrefs.isNotifyDone(this@MuseSessionActivity)) return
            val name = AccountStore.nameOf(this@MuseSessionActivity, slotId) ?: "Muse"
            NotificationHelper.notifyReplyDone(
                this@MuseSessionActivity,
                slotId,
                name,
                this@MuseSessionActivity::class.java,
            )
        }
    }

    // --------------------------------------------------------------- helpers

    private fun injectDraft(view: WebView?) {
        val draft = intent?.getStringExtra(EXTRA_DRAFT)?.takeIf { it.isNotBlank() } ?: return
        val quoted = org.json.JSONObject.quote(draft)
        val js = "(function(){var t=$quoted;var e=document.querySelector('textarea,[contenteditable=true]');if(!e)return 'none';e.focus();if(e.tagName==='TEXTAREA'||e.tagName==='INPUT'){var s=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(e),'value');if(s&&s.set)s.set.call(e,t);else e.value=t;}else{e.textContent=t;}e.dispatchEvent(new InputEvent('input',{bubbles:true,inputType:'insertText',data:t}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'ok';})()"
        view?.postDelayed({ view.evaluateJavascript(js, null) }, 1200)
        view?.postDelayed({ view.evaluateJavascript(js, null) }, 3500)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private object Scripts {
        /**
         * Intercepts clicks on blob: links (the way chat attachments are
         * served), fetches the blob inside the page and forwards its
         * bytes to the native FileBridge as base64. Ordinary http(s)
         * links are left alone for the DownloadManager path.
         */
        const val BLOB_DOWNLOAD_JS = """
            (function() {
              if (window.__mmaBlobBridge) return;
              window.__mmaBlobBridge = true;
              document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a') : null;
                if (!a) return;
                var href = a.getAttribute('href') || '';
                if (href.indexOf('blob:') !== 0) return;
                e.preventDefault();
                e.stopPropagation();
                var filename = a.getAttribute('download') || 'muse-download';
                fetch(href).then(function(r) { return r.blob(); })
                  .then(function(blob) {
                    var reader = new FileReader();
                    reader.onloadend = function() {
                      var b64 = String(reader.result || '').split(',')[1] || '';
                      window.MuseFileBridge.saveBlob(
                        b64, filename, blob.type || 'application/octet-stream');
                    };
                    reader.onerror = function() {
                      window.MuseFileBridge.onError('read failed');
                    };
                    reader.readAsDataURL(blob);
                  })
                  .catch(function(err) {
                    window.MuseFileBridge.onError(String(err));
                  });
              }, true);
            })();
        """

        /**
         * Watches the page text: while a reply streams in, the visible
         * text keeps growing. When growth stops for a few seconds after
         * a substantial amount arrived, the reply counts as finished
         * and the native NotifyBridge is called. Deliberately generic:
         * it does not depend on muse.ai's DOM structure.
         */
        const val REPLY_WATCH_JS = """
            (function() {
              if (window.__mmaReplyWatch) return;
              window.__mmaReplyWatch = true;
              var lastLen = -1;
              var streaming = false;
              var grown = 0;
              var lastChange = 0;
              function textLen() {
                try {
                  return ((document.body && document.body.innerText) || '').length;
                } catch (e) { return 0; }
              }
              setInterval(function() {
                var len = textLen();
                var now = Date.now();
                if (lastLen < 0) { lastLen = len; return; }
                var delta = len - lastLen;
                lastLen = len;
                if (delta > 30) {
                  streaming = true;
                  grown += delta;
                  lastChange = now;
                } else if (streaming && delta !== 0) {
                  lastChange = now;
                }
                if (streaming && now - lastChange > 3000) {
                  streaming = false;
                  if (grown > 80) {
                    try { window.MuseNotifyBridge.onReplyFinished(); } catch (e) {}
                  }
                  grown = 0;
                }
              }, 1000);
            })();
        """
    }
}

// One concrete subclass per account slot, acc_01 .. acc_1000. They must
// be separate classes (not activity-aliases): an alias cannot override
// its target's android:process, so aliased slots would share one process
// and one WebView profile; Android also matches an already running
// activity by its real class when reordering to front, so shared classes
// would make opening one account surface another account's session.
class Session01Activity : MuseSessionActivity()
class Session02Activity : MuseSessionActivity()
class Session03Activity : MuseSessionActivity()
class Session04Activity : MuseSessionActivity()
class Session05Activity : MuseSessionActivity()
class Session06Activity : MuseSessionActivity()
class Session07Activity : MuseSessionActivity()
class Session08Activity : MuseSessionActivity()
class Session09Activity : MuseSessionActivity()
class Session10Activity : MuseSessionActivity()
class Session11Activity : MuseSessionActivity()
class Session12Activity : MuseSessionActivity()
class Session13Activity : MuseSessionActivity()
class Session14Activity : MuseSessionActivity()
class Session15Activity : MuseSessionActivity()
class Session16Activity : MuseSessionActivity()
class Session17Activity : MuseSessionActivity()
class Session18Activity : MuseSessionActivity()
class Session19Activity : MuseSessionActivity()
class Session20Activity : MuseSessionActivity()
class Session21Activity : MuseSessionActivity()
class Session22Activity : MuseSessionActivity()
class Session23Activity : MuseSessionActivity()
class Session24Activity : MuseSessionActivity()
class Session25Activity : MuseSessionActivity()
class Session26Activity : MuseSessionActivity()
class Session27Activity : MuseSessionActivity()
class Session28Activity : MuseSessionActivity()
class Session29Activity : MuseSessionActivity()
class Session30Activity : MuseSessionActivity()
class Session31Activity : MuseSessionActivity()
class Session32Activity : MuseSessionActivity()
class Session33Activity : MuseSessionActivity()
class Session34Activity : MuseSessionActivity()
class Session35Activity : MuseSessionActivity()
class Session36Activity : MuseSessionActivity()
class Session37Activity : MuseSessionActivity()
class Session38Activity : MuseSessionActivity()
class Session39Activity : MuseSessionActivity()
class Session40Activity : MuseSessionActivity()
class Session41Activity : MuseSessionActivity()
class Session42Activity : MuseSessionActivity()
class Session43Activity : MuseSessionActivity()
class Session44Activity : MuseSessionActivity()
class Session45Activity : MuseSessionActivity()
class Session46Activity : MuseSessionActivity()
class Session47Activity : MuseSessionActivity()
class Session48Activity : MuseSessionActivity()
class Session49Activity : MuseSessionActivity()
class Session50Activity : MuseSessionActivity()
class Session51Activity : MuseSessionActivity()
class Session52Activity : MuseSessionActivity()
class Session53Activity : MuseSessionActivity()
class Session54Activity : MuseSessionActivity()
class Session55Activity : MuseSessionActivity()
class Session56Activity : MuseSessionActivity()
class Session57Activity : MuseSessionActivity()
class Session58Activity : MuseSessionActivity()
class Session59Activity : MuseSessionActivity()
class Session60Activity : MuseSessionActivity()
class Session61Activity : MuseSessionActivity()
class Session62Activity : MuseSessionActivity()
class Session63Activity : MuseSessionActivity()
class Session64Activity : MuseSessionActivity()
class Session65Activity : MuseSessionActivity()
class Session66Activity : MuseSessionActivity()
class Session67Activity : MuseSessionActivity()
class Session68Activity : MuseSessionActivity()
class Session69Activity : MuseSessionActivity()
class Session70Activity : MuseSessionActivity()
class Session71Activity : MuseSessionActivity()
class Session72Activity : MuseSessionActivity()
class Session73Activity : MuseSessionActivity()
class Session74Activity : MuseSessionActivity()
class Session75Activity : MuseSessionActivity()
class Session76Activity : MuseSessionActivity()
class Session77Activity : MuseSessionActivity()
class Session78Activity : MuseSessionActivity()
class Session79Activity : MuseSessionActivity()
class Session80Activity : MuseSessionActivity()
class Session81Activity : MuseSessionActivity()
class Session82Activity : MuseSessionActivity()
class Session83Activity : MuseSessionActivity()
class Session84Activity : MuseSessionActivity()
class Session85Activity : MuseSessionActivity()
class Session86Activity : MuseSessionActivity()
class Session87Activity : MuseSessionActivity()
class Session88Activity : MuseSessionActivity()
class Session89Activity : MuseSessionActivity()
class Session90Activity : MuseSessionActivity()
class Session91Activity : MuseSessionActivity()
class Session92Activity : MuseSessionActivity()
class Session93Activity : MuseSessionActivity()
class Session94Activity : MuseSessionActivity()
class Session95Activity : MuseSessionActivity()
class Session96Activity : MuseSessionActivity()
class Session97Activity : MuseSessionActivity()
class Session98Activity : MuseSessionActivity()
class Session99Activity : MuseSessionActivity()
class Session100Activity : MuseSessionActivity()
class Session101Activity : MuseSessionActivity()
class Session102Activity : MuseSessionActivity()
class Session103Activity : MuseSessionActivity()
class Session104Activity : MuseSessionActivity()
class Session105Activity : MuseSessionActivity()
class Session106Activity : MuseSessionActivity()
class Session107Activity : MuseSessionActivity()
class Session108Activity : MuseSessionActivity()
class Session109Activity : MuseSessionActivity()
class Session110Activity : MuseSessionActivity()
class Session111Activity : MuseSessionActivity()
class Session112Activity : MuseSessionActivity()
class Session113Activity : MuseSessionActivity()
class Session114Activity : MuseSessionActivity()
class Session115Activity : MuseSessionActivity()
class Session116Activity : MuseSessionActivity()
class Session117Activity : MuseSessionActivity()
class Session118Activity : MuseSessionActivity()
class Session119Activity : MuseSessionActivity()
class Session120Activity : MuseSessionActivity()
class Session121Activity : MuseSessionActivity()
class Session122Activity : MuseSessionActivity()
class Session123Activity : MuseSessionActivity()
class Session124Activity : MuseSessionActivity()
class Session125Activity : MuseSessionActivity()
class Session126Activity : MuseSessionActivity()
class Session127Activity : MuseSessionActivity()
class Session128Activity : MuseSessionActivity()
class Session129Activity : MuseSessionActivity()
class Session130Activity : MuseSessionActivity()
class Session131Activity : MuseSessionActivity()
class Session132Activity : MuseSessionActivity()
class Session133Activity : MuseSessionActivity()
class Session134Activity : MuseSessionActivity()
class Session135Activity : MuseSessionActivity()
class Session136Activity : MuseSessionActivity()
class Session137Activity : MuseSessionActivity()
class Session138Activity : MuseSessionActivity()
class Session139Activity : MuseSessionActivity()
class Session140Activity : MuseSessionActivity()
class Session141Activity : MuseSessionActivity()
class Session142Activity : MuseSessionActivity()
class Session143Activity : MuseSessionActivity()
class Session144Activity : MuseSessionActivity()
class Session145Activity : MuseSessionActivity()
class Session146Activity : MuseSessionActivity()
class Session147Activity : MuseSessionActivity()
class Session148Activity : MuseSessionActivity()
class Session149Activity : MuseSessionActivity()
class Session150Activity : MuseSessionActivity()
class Session151Activity : MuseSessionActivity()
class Session152Activity : MuseSessionActivity()
class Session153Activity : MuseSessionActivity()
class Session154Activity : MuseSessionActivity()
class Session155Activity : MuseSessionActivity()
class Session156Activity : MuseSessionActivity()
class Session157Activity : MuseSessionActivity()
class Session158Activity : MuseSessionActivity()
class Session159Activity : MuseSessionActivity()
class Session160Activity : MuseSessionActivity()
class Session161Activity : MuseSessionActivity()
class Session162Activity : MuseSessionActivity()
class Session163Activity : MuseSessionActivity()
class Session164Activity : MuseSessionActivity()
class Session165Activity : MuseSessionActivity()
class Session166Activity : MuseSessionActivity()
class Session167Activity : MuseSessionActivity()
class Session168Activity : MuseSessionActivity()
class Session169Activity : MuseSessionActivity()
class Session170Activity : MuseSessionActivity()
class Session171Activity : MuseSessionActivity()
class Session172Activity : MuseSessionActivity()
class Session173Activity : MuseSessionActivity()
class Session174Activity : MuseSessionActivity()
class Session175Activity : MuseSessionActivity()
class Session176Activity : MuseSessionActivity()
class Session177Activity : MuseSessionActivity()
class Session178Activity : MuseSessionActivity()
class Session179Activity : MuseSessionActivity()
class Session180Activity : MuseSessionActivity()
class Session181Activity : MuseSessionActivity()
class Session182Activity : MuseSessionActivity()
class Session183Activity : MuseSessionActivity()
class Session184Activity : MuseSessionActivity()
class Session185Activity : MuseSessionActivity()
class Session186Activity : MuseSessionActivity()
class Session187Activity : MuseSessionActivity()
class Session188Activity : MuseSessionActivity()
class Session189Activity : MuseSessionActivity()
class Session190Activity : MuseSessionActivity()
class Session191Activity : MuseSessionActivity()
class Session192Activity : MuseSessionActivity()
class Session193Activity : MuseSessionActivity()
class Session194Activity : MuseSessionActivity()
class Session195Activity : MuseSessionActivity()
class Session196Activity : MuseSessionActivity()
class Session197Activity : MuseSessionActivity()
class Session198Activity : MuseSessionActivity()
class Session199Activity : MuseSessionActivity()
class Session200Activity : MuseSessionActivity()
class Session201Activity : MuseSessionActivity()
class Session202Activity : MuseSessionActivity()
class Session203Activity : MuseSessionActivity()
class Session204Activity : MuseSessionActivity()
class Session205Activity : MuseSessionActivity()
class Session206Activity : MuseSessionActivity()
class Session207Activity : MuseSessionActivity()
class Session208Activity : MuseSessionActivity()
class Session209Activity : MuseSessionActivity()
class Session210Activity : MuseSessionActivity()
class Session211Activity : MuseSessionActivity()
class Session212Activity : MuseSessionActivity()
class Session213Activity : MuseSessionActivity()
class Session214Activity : MuseSessionActivity()
class Session215Activity : MuseSessionActivity()
class Session216Activity : MuseSessionActivity()
class Session217Activity : MuseSessionActivity()
class Session218Activity : MuseSessionActivity()
class Session219Activity : MuseSessionActivity()
class Session220Activity : MuseSessionActivity()
class Session221Activity : MuseSessionActivity()
class Session222Activity : MuseSessionActivity()
class Session223Activity : MuseSessionActivity()
class Session224Activity : MuseSessionActivity()
class Session225Activity : MuseSessionActivity()
class Session226Activity : MuseSessionActivity()
class Session227Activity : MuseSessionActivity()
class Session228Activity : MuseSessionActivity()
class Session229Activity : MuseSessionActivity()
class Session230Activity : MuseSessionActivity()
class Session231Activity : MuseSessionActivity()
class Session232Activity : MuseSessionActivity()
class Session233Activity : MuseSessionActivity()
class Session234Activity : MuseSessionActivity()
class Session235Activity : MuseSessionActivity()
class Session236Activity : MuseSessionActivity()
class Session237Activity : MuseSessionActivity()
class Session238Activity : MuseSessionActivity()
class Session239Activity : MuseSessionActivity()
class Session240Activity : MuseSessionActivity()
class Session241Activity : MuseSessionActivity()
class Session242Activity : MuseSessionActivity()
class Session243Activity : MuseSessionActivity()
class Session244Activity : MuseSessionActivity()
class Session245Activity : MuseSessionActivity()
class Session246Activity : MuseSessionActivity()
class Session247Activity : MuseSessionActivity()
class Session248Activity : MuseSessionActivity()
class Session249Activity : MuseSessionActivity()
class Session250Activity : MuseSessionActivity()
class Session251Activity : MuseSessionActivity()
class Session252Activity : MuseSessionActivity()
class Session253Activity : MuseSessionActivity()
class Session254Activity : MuseSessionActivity()
class Session255Activity : MuseSessionActivity()
class Session256Activity : MuseSessionActivity()
class Session257Activity : MuseSessionActivity()
class Session258Activity : MuseSessionActivity()
class Session259Activity : MuseSessionActivity()
class Session260Activity : MuseSessionActivity()
class Session261Activity : MuseSessionActivity()
class Session262Activity : MuseSessionActivity()
class Session263Activity : MuseSessionActivity()
class Session264Activity : MuseSessionActivity()
class Session265Activity : MuseSessionActivity()
class Session266Activity : MuseSessionActivity()
class Session267Activity : MuseSessionActivity()
class Session268Activity : MuseSessionActivity()
class Session269Activity : MuseSessionActivity()
class Session270Activity : MuseSessionActivity()
class Session271Activity : MuseSessionActivity()
class Session272Activity : MuseSessionActivity()
class Session273Activity : MuseSessionActivity()
class Session274Activity : MuseSessionActivity()
class Session275Activity : MuseSessionActivity()
class Session276Activity : MuseSessionActivity()
class Session277Activity : MuseSessionActivity()
class Session278Activity : MuseSessionActivity()
class Session279Activity : MuseSessionActivity()
class Session280Activity : MuseSessionActivity()
class Session281Activity : MuseSessionActivity()
class Session282Activity : MuseSessionActivity()
class Session283Activity : MuseSessionActivity()
class Session284Activity : MuseSessionActivity()
class Session285Activity : MuseSessionActivity()
class Session286Activity : MuseSessionActivity()
class Session287Activity : MuseSessionActivity()
class Session288Activity : MuseSessionActivity()
class Session289Activity : MuseSessionActivity()
class Session290Activity : MuseSessionActivity()
class Session291Activity : MuseSessionActivity()
class Session292Activity : MuseSessionActivity()
class Session293Activity : MuseSessionActivity()
class Session294Activity : MuseSessionActivity()
class Session295Activity : MuseSessionActivity()
class Session296Activity : MuseSessionActivity()
class Session297Activity : MuseSessionActivity()
class Session298Activity : MuseSessionActivity()
class Session299Activity : MuseSessionActivity()
class Session300Activity : MuseSessionActivity()
class Session301Activity : MuseSessionActivity()
class Session302Activity : MuseSessionActivity()
class Session303Activity : MuseSessionActivity()
class Session304Activity : MuseSessionActivity()
class Session305Activity : MuseSessionActivity()
class Session306Activity : MuseSessionActivity()
class Session307Activity : MuseSessionActivity()
class Session308Activity : MuseSessionActivity()
class Session309Activity : MuseSessionActivity()
class Session310Activity : MuseSessionActivity()
class Session311Activity : MuseSessionActivity()
class Session312Activity : MuseSessionActivity()
class Session313Activity : MuseSessionActivity()
class Session314Activity : MuseSessionActivity()
class Session315Activity : MuseSessionActivity()
class Session316Activity : MuseSessionActivity()
class Session317Activity : MuseSessionActivity()
class Session318Activity : MuseSessionActivity()
class Session319Activity : MuseSessionActivity()
class Session320Activity : MuseSessionActivity()
class Session321Activity : MuseSessionActivity()
class Session322Activity : MuseSessionActivity()
class Session323Activity : MuseSessionActivity()
class Session324Activity : MuseSessionActivity()
class Session325Activity : MuseSessionActivity()
class Session326Activity : MuseSessionActivity()
class Session327Activity : MuseSessionActivity()
class Session328Activity : MuseSessionActivity()
class Session329Activity : MuseSessionActivity()
class Session330Activity : MuseSessionActivity()
class Session331Activity : MuseSessionActivity()
class Session332Activity : MuseSessionActivity()
class Session333Activity : MuseSessionActivity()
class Session334Activity : MuseSessionActivity()
class Session335Activity : MuseSessionActivity()
class Session336Activity : MuseSessionActivity()
class Session337Activity : MuseSessionActivity()
class Session338Activity : MuseSessionActivity()
class Session339Activity : MuseSessionActivity()
class Session340Activity : MuseSessionActivity()
class Session341Activity : MuseSessionActivity()
class Session342Activity : MuseSessionActivity()
class Session343Activity : MuseSessionActivity()
class Session344Activity : MuseSessionActivity()
class Session345Activity : MuseSessionActivity()
class Session346Activity : MuseSessionActivity()
class Session347Activity : MuseSessionActivity()
class Session348Activity : MuseSessionActivity()
class Session349Activity : MuseSessionActivity()
class Session350Activity : MuseSessionActivity()
class Session351Activity : MuseSessionActivity()
class Session352Activity : MuseSessionActivity()
class Session353Activity : MuseSessionActivity()
class Session354Activity : MuseSessionActivity()
class Session355Activity : MuseSessionActivity()
class Session356Activity : MuseSessionActivity()
class Session357Activity : MuseSessionActivity()
class Session358Activity : MuseSessionActivity()
class Session359Activity : MuseSessionActivity()
class Session360Activity : MuseSessionActivity()
class Session361Activity : MuseSessionActivity()
class Session362Activity : MuseSessionActivity()
class Session363Activity : MuseSessionActivity()
class Session364Activity : MuseSessionActivity()
class Session365Activity : MuseSessionActivity()
class Session366Activity : MuseSessionActivity()
class Session367Activity : MuseSessionActivity()
class Session368Activity : MuseSessionActivity()
class Session369Activity : MuseSessionActivity()
class Session370Activity : MuseSessionActivity()
class Session371Activity : MuseSessionActivity()
class Session372Activity : MuseSessionActivity()
class Session373Activity : MuseSessionActivity()
class Session374Activity : MuseSessionActivity()
class Session375Activity : MuseSessionActivity()
class Session376Activity : MuseSessionActivity()
class Session377Activity : MuseSessionActivity()
class Session378Activity : MuseSessionActivity()
class Session379Activity : MuseSessionActivity()
class Session380Activity : MuseSessionActivity()
class Session381Activity : MuseSessionActivity()
class Session382Activity : MuseSessionActivity()
class Session383Activity : MuseSessionActivity()
class Session384Activity : MuseSessionActivity()
class Session385Activity : MuseSessionActivity()
class Session386Activity : MuseSessionActivity()
class Session387Activity : MuseSessionActivity()
class Session388Activity : MuseSessionActivity()
class Session389Activity : MuseSessionActivity()
class Session390Activity : MuseSessionActivity()
class Session391Activity : MuseSessionActivity()
class Session392Activity : MuseSessionActivity()
class Session393Activity : MuseSessionActivity()
class Session394Activity : MuseSessionActivity()
class Session395Activity : MuseSessionActivity()
class Session396Activity : MuseSessionActivity()
class Session397Activity : MuseSessionActivity()
class Session398Activity : MuseSessionActivity()
class Session399Activity : MuseSessionActivity()
class Session400Activity : MuseSessionActivity()
class Session401Activity : MuseSessionActivity()
class Session402Activity : MuseSessionActivity()
class Session403Activity : MuseSessionActivity()
class Session404Activity : MuseSessionActivity()
class Session405Activity : MuseSessionActivity()
class Session406Activity : MuseSessionActivity()
class Session407Activity : MuseSessionActivity()
class Session408Activity : MuseSessionActivity()
class Session409Activity : MuseSessionActivity()
class Session410Activity : MuseSessionActivity()
class Session411Activity : MuseSessionActivity()
class Session412Activity : MuseSessionActivity()
class Session413Activity : MuseSessionActivity()
class Session414Activity : MuseSessionActivity()
class Session415Activity : MuseSessionActivity()
class Session416Activity : MuseSessionActivity()
class Session417Activity : MuseSessionActivity()
class Session418Activity : MuseSessionActivity()
class Session419Activity : MuseSessionActivity()
class Session420Activity : MuseSessionActivity()
class Session421Activity : MuseSessionActivity()
class Session422Activity : MuseSessionActivity()
class Session423Activity : MuseSessionActivity()
class Session424Activity : MuseSessionActivity()
class Session425Activity : MuseSessionActivity()
class Session426Activity : MuseSessionActivity()
class Session427Activity : MuseSessionActivity()
class Session428Activity : MuseSessionActivity()
class Session429Activity : MuseSessionActivity()
class Session430Activity : MuseSessionActivity()
class Session431Activity : MuseSessionActivity()
class Session432Activity : MuseSessionActivity()
class Session433Activity : MuseSessionActivity()
class Session434Activity : MuseSessionActivity()
class Session435Activity : MuseSessionActivity()
class Session436Activity : MuseSessionActivity()
class Session437Activity : MuseSessionActivity()
class Session438Activity : MuseSessionActivity()
class Session439Activity : MuseSessionActivity()
class Session440Activity : MuseSessionActivity()
class Session441Activity : MuseSessionActivity()
class Session442Activity : MuseSessionActivity()
class Session443Activity : MuseSessionActivity()
class Session444Activity : MuseSessionActivity()
class Session445Activity : MuseSessionActivity()
class Session446Activity : MuseSessionActivity()
class Session447Activity : MuseSessionActivity()
class Session448Activity : MuseSessionActivity()
class Session449Activity : MuseSessionActivity()
class Session450Activity : MuseSessionActivity()
class Session451Activity : MuseSessionActivity()
class Session452Activity : MuseSessionActivity()
class Session453Activity : MuseSessionActivity()
class Session454Activity : MuseSessionActivity()
class Session455Activity : MuseSessionActivity()
class Session456Activity : MuseSessionActivity()
class Session457Activity : MuseSessionActivity()
class Session458Activity : MuseSessionActivity()
class Session459Activity : MuseSessionActivity()
class Session460Activity : MuseSessionActivity()
class Session461Activity : MuseSessionActivity()
class Session462Activity : MuseSessionActivity()
class Session463Activity : MuseSessionActivity()
class Session464Activity : MuseSessionActivity()
class Session465Activity : MuseSessionActivity()
class Session466Activity : MuseSessionActivity()
class Session467Activity : MuseSessionActivity()
class Session468Activity : MuseSessionActivity()
class Session469Activity : MuseSessionActivity()
class Session470Activity : MuseSessionActivity()
class Session471Activity : MuseSessionActivity()
class Session472Activity : MuseSessionActivity()
class Session473Activity : MuseSessionActivity()
class Session474Activity : MuseSessionActivity()
class Session475Activity : MuseSessionActivity()
class Session476Activity : MuseSessionActivity()
class Session477Activity : MuseSessionActivity()
class Session478Activity : MuseSessionActivity()
class Session479Activity : MuseSessionActivity()
class Session480Activity : MuseSessionActivity()
class Session481Activity : MuseSessionActivity()
class Session482Activity : MuseSessionActivity()
class Session483Activity : MuseSessionActivity()
class Session484Activity : MuseSessionActivity()
class Session485Activity : MuseSessionActivity()
class Session486Activity : MuseSessionActivity()
class Session487Activity : MuseSessionActivity()
class Session488Activity : MuseSessionActivity()
class Session489Activity : MuseSessionActivity()
class Session490Activity : MuseSessionActivity()
class Session491Activity : MuseSessionActivity()
class Session492Activity : MuseSessionActivity()
class Session493Activity : MuseSessionActivity()
class Session494Activity : MuseSessionActivity()
class Session495Activity : MuseSessionActivity()
class Session496Activity : MuseSessionActivity()
class Session497Activity : MuseSessionActivity()
class Session498Activity : MuseSessionActivity()
class Session499Activity : MuseSessionActivity()
class Session500Activity : MuseSessionActivity()
class Session501Activity : MuseSessionActivity()
class Session502Activity : MuseSessionActivity()
class Session503Activity : MuseSessionActivity()
class Session504Activity : MuseSessionActivity()
class Session505Activity : MuseSessionActivity()
class Session506Activity : MuseSessionActivity()
class Session507Activity : MuseSessionActivity()
class Session508Activity : MuseSessionActivity()
class Session509Activity : MuseSessionActivity()
class Session510Activity : MuseSessionActivity()
class Session511Activity : MuseSessionActivity()
class Session512Activity : MuseSessionActivity()
class Session513Activity : MuseSessionActivity()
class Session514Activity : MuseSessionActivity()
class Session515Activity : MuseSessionActivity()
class Session516Activity : MuseSessionActivity()
class Session517Activity : MuseSessionActivity()
class Session518Activity : MuseSessionActivity()
class Session519Activity : MuseSessionActivity()
class Session520Activity : MuseSessionActivity()
class Session521Activity : MuseSessionActivity()
class Session522Activity : MuseSessionActivity()
class Session523Activity : MuseSessionActivity()
class Session524Activity : MuseSessionActivity()
class Session525Activity : MuseSessionActivity()
class Session526Activity : MuseSessionActivity()
class Session527Activity : MuseSessionActivity()
class Session528Activity : MuseSessionActivity()
class Session529Activity : MuseSessionActivity()
class Session530Activity : MuseSessionActivity()
class Session531Activity : MuseSessionActivity()
class Session532Activity : MuseSessionActivity()
class Session533Activity : MuseSessionActivity()
class Session534Activity : MuseSessionActivity()
class Session535Activity : MuseSessionActivity()
class Session536Activity : MuseSessionActivity()
class Session537Activity : MuseSessionActivity()
class Session538Activity : MuseSessionActivity()
class Session539Activity : MuseSessionActivity()
class Session540Activity : MuseSessionActivity()
class Session541Activity : MuseSessionActivity()
class Session542Activity : MuseSessionActivity()
class Session543Activity : MuseSessionActivity()
class Session544Activity : MuseSessionActivity()
class Session545Activity : MuseSessionActivity()
class Session546Activity : MuseSessionActivity()
class Session547Activity : MuseSessionActivity()
class Session548Activity : MuseSessionActivity()
class Session549Activity : MuseSessionActivity()
class Session550Activity : MuseSessionActivity()
class Session551Activity : MuseSessionActivity()
class Session552Activity : MuseSessionActivity()
class Session553Activity : MuseSessionActivity()
class Session554Activity : MuseSessionActivity()
class Session555Activity : MuseSessionActivity()
class Session556Activity : MuseSessionActivity()
class Session557Activity : MuseSessionActivity()
class Session558Activity : MuseSessionActivity()
class Session559Activity : MuseSessionActivity()
class Session560Activity : MuseSessionActivity()
class Session561Activity : MuseSessionActivity()
class Session562Activity : MuseSessionActivity()
class Session563Activity : MuseSessionActivity()
class Session564Activity : MuseSessionActivity()
class Session565Activity : MuseSessionActivity()
class Session566Activity : MuseSessionActivity()
class Session567Activity : MuseSessionActivity()
class Session568Activity : MuseSessionActivity()
class Session569Activity : MuseSessionActivity()
class Session570Activity : MuseSessionActivity()
class Session571Activity : MuseSessionActivity()
class Session572Activity : MuseSessionActivity()
class Session573Activity : MuseSessionActivity()
class Session574Activity : MuseSessionActivity()
class Session575Activity : MuseSessionActivity()
class Session576Activity : MuseSessionActivity()
class Session577Activity : MuseSessionActivity()
class Session578Activity : MuseSessionActivity()
class Session579Activity : MuseSessionActivity()
class Session580Activity : MuseSessionActivity()
class Session581Activity : MuseSessionActivity()
class Session582Activity : MuseSessionActivity()
class Session583Activity : MuseSessionActivity()
class Session584Activity : MuseSessionActivity()
class Session585Activity : MuseSessionActivity()
class Session586Activity : MuseSessionActivity()
class Session587Activity : MuseSessionActivity()
class Session588Activity : MuseSessionActivity()
class Session589Activity : MuseSessionActivity()
class Session590Activity : MuseSessionActivity()
class Session591Activity : MuseSessionActivity()
class Session592Activity : MuseSessionActivity()
class Session593Activity : MuseSessionActivity()
class Session594Activity : MuseSessionActivity()
class Session595Activity : MuseSessionActivity()
class Session596Activity : MuseSessionActivity()
class Session597Activity : MuseSessionActivity()
class Session598Activity : MuseSessionActivity()
class Session599Activity : MuseSessionActivity()
class Session600Activity : MuseSessionActivity()
class Session601Activity : MuseSessionActivity()
class Session602Activity : MuseSessionActivity()
class Session603Activity : MuseSessionActivity()
class Session604Activity : MuseSessionActivity()
class Session605Activity : MuseSessionActivity()
class Session606Activity : MuseSessionActivity()
class Session607Activity : MuseSessionActivity()
class Session608Activity : MuseSessionActivity()
class Session609Activity : MuseSessionActivity()
class Session610Activity : MuseSessionActivity()
class Session611Activity : MuseSessionActivity()
class Session612Activity : MuseSessionActivity()
class Session613Activity : MuseSessionActivity()
class Session614Activity : MuseSessionActivity()
class Session615Activity : MuseSessionActivity()
class Session616Activity : MuseSessionActivity()
class Session617Activity : MuseSessionActivity()
class Session618Activity : MuseSessionActivity()
class Session619Activity : MuseSessionActivity()
class Session620Activity : MuseSessionActivity()
class Session621Activity : MuseSessionActivity()
class Session622Activity : MuseSessionActivity()
class Session623Activity : MuseSessionActivity()
class Session624Activity : MuseSessionActivity()
class Session625Activity : MuseSessionActivity()
class Session626Activity : MuseSessionActivity()
class Session627Activity : MuseSessionActivity()
class Session628Activity : MuseSessionActivity()
class Session629Activity : MuseSessionActivity()
class Session630Activity : MuseSessionActivity()
class Session631Activity : MuseSessionActivity()
class Session632Activity : MuseSessionActivity()
class Session633Activity : MuseSessionActivity()
class Session634Activity : MuseSessionActivity()
class Session635Activity : MuseSessionActivity()
class Session636Activity : MuseSessionActivity()
class Session637Activity : MuseSessionActivity()
class Session638Activity : MuseSessionActivity()
class Session639Activity : MuseSessionActivity()
class Session640Activity : MuseSessionActivity()
class Session641Activity : MuseSessionActivity()
class Session642Activity : MuseSessionActivity()
class Session643Activity : MuseSessionActivity()
class Session644Activity : MuseSessionActivity()
class Session645Activity : MuseSessionActivity()
class Session646Activity : MuseSessionActivity()
class Session647Activity : MuseSessionActivity()
class Session648Activity : MuseSessionActivity()
class Session649Activity : MuseSessionActivity()
class Session650Activity : MuseSessionActivity()
class Session651Activity : MuseSessionActivity()
class Session652Activity : MuseSessionActivity()
class Session653Activity : MuseSessionActivity()
class Session654Activity : MuseSessionActivity()
class Session655Activity : MuseSessionActivity()
class Session656Activity : MuseSessionActivity()
class Session657Activity : MuseSessionActivity()
class Session658Activity : MuseSessionActivity()
class Session659Activity : MuseSessionActivity()
class Session660Activity : MuseSessionActivity()
class Session661Activity : MuseSessionActivity()
class Session662Activity : MuseSessionActivity()
class Session663Activity : MuseSessionActivity()
class Session664Activity : MuseSessionActivity()
class Session665Activity : MuseSessionActivity()
class Session666Activity : MuseSessionActivity()
class Session667Activity : MuseSessionActivity()
class Session668Activity : MuseSessionActivity()
class Session669Activity : MuseSessionActivity()
class Session670Activity : MuseSessionActivity()
class Session671Activity : MuseSessionActivity()
class Session672Activity : MuseSessionActivity()
class Session673Activity : MuseSessionActivity()
class Session674Activity : MuseSessionActivity()
class Session675Activity : MuseSessionActivity()
class Session676Activity : MuseSessionActivity()
class Session677Activity : MuseSessionActivity()
class Session678Activity : MuseSessionActivity()
class Session679Activity : MuseSessionActivity()
class Session680Activity : MuseSessionActivity()
class Session681Activity : MuseSessionActivity()
class Session682Activity : MuseSessionActivity()
class Session683Activity : MuseSessionActivity()
class Session684Activity : MuseSessionActivity()
class Session685Activity : MuseSessionActivity()
class Session686Activity : MuseSessionActivity()
class Session687Activity : MuseSessionActivity()
class Session688Activity : MuseSessionActivity()
class Session689Activity : MuseSessionActivity()
class Session690Activity : MuseSessionActivity()
class Session691Activity : MuseSessionActivity()
class Session692Activity : MuseSessionActivity()
class Session693Activity : MuseSessionActivity()
class Session694Activity : MuseSessionActivity()
class Session695Activity : MuseSessionActivity()
class Session696Activity : MuseSessionActivity()
class Session697Activity : MuseSessionActivity()
class Session698Activity : MuseSessionActivity()
class Session699Activity : MuseSessionActivity()
class Session700Activity : MuseSessionActivity()
class Session701Activity : MuseSessionActivity()
class Session702Activity : MuseSessionActivity()
class Session703Activity : MuseSessionActivity()
class Session704Activity : MuseSessionActivity()
class Session705Activity : MuseSessionActivity()
class Session706Activity : MuseSessionActivity()
class Session707Activity : MuseSessionActivity()
class Session708Activity : MuseSessionActivity()
class Session709Activity : MuseSessionActivity()
class Session710Activity : MuseSessionActivity()
class Session711Activity : MuseSessionActivity()
class Session712Activity : MuseSessionActivity()
class Session713Activity : MuseSessionActivity()
class Session714Activity : MuseSessionActivity()
class Session715Activity : MuseSessionActivity()
class Session716Activity : MuseSessionActivity()
class Session717Activity : MuseSessionActivity()
class Session718Activity : MuseSessionActivity()
class Session719Activity : MuseSessionActivity()
class Session720Activity : MuseSessionActivity()
class Session721Activity : MuseSessionActivity()
class Session722Activity : MuseSessionActivity()
class Session723Activity : MuseSessionActivity()
class Session724Activity : MuseSessionActivity()
class Session725Activity : MuseSessionActivity()
class Session726Activity : MuseSessionActivity()
class Session727Activity : MuseSessionActivity()
class Session728Activity : MuseSessionActivity()
class Session729Activity : MuseSessionActivity()
class Session730Activity : MuseSessionActivity()
class Session731Activity : MuseSessionActivity()
class Session732Activity : MuseSessionActivity()
class Session733Activity : MuseSessionActivity()
class Session734Activity : MuseSessionActivity()
class Session735Activity : MuseSessionActivity()
class Session736Activity : MuseSessionActivity()
class Session737Activity : MuseSessionActivity()
class Session738Activity : MuseSessionActivity()
class Session739Activity : MuseSessionActivity()
class Session740Activity : MuseSessionActivity()
class Session741Activity : MuseSessionActivity()
class Session742Activity : MuseSessionActivity()
class Session743Activity : MuseSessionActivity()
class Session744Activity : MuseSessionActivity()
class Session745Activity : MuseSessionActivity()
class Session746Activity : MuseSessionActivity()
class Session747Activity : MuseSessionActivity()
class Session748Activity : MuseSessionActivity()
class Session749Activity : MuseSessionActivity()
class Session750Activity : MuseSessionActivity()
class Session751Activity : MuseSessionActivity()
class Session752Activity : MuseSessionActivity()
class Session753Activity : MuseSessionActivity()
class Session754Activity : MuseSessionActivity()
class Session755Activity : MuseSessionActivity()
class Session756Activity : MuseSessionActivity()
class Session757Activity : MuseSessionActivity()
class Session758Activity : MuseSessionActivity()
class Session759Activity : MuseSessionActivity()
class Session760Activity : MuseSessionActivity()
class Session761Activity : MuseSessionActivity()
class Session762Activity : MuseSessionActivity()
class Session763Activity : MuseSessionActivity()
class Session764Activity : MuseSessionActivity()
class Session765Activity : MuseSessionActivity()
class Session766Activity : MuseSessionActivity()
class Session767Activity : MuseSessionActivity()
class Session768Activity : MuseSessionActivity()
class Session769Activity : MuseSessionActivity()
class Session770Activity : MuseSessionActivity()
class Session771Activity : MuseSessionActivity()
class Session772Activity : MuseSessionActivity()
class Session773Activity : MuseSessionActivity()
class Session774Activity : MuseSessionActivity()
class Session775Activity : MuseSessionActivity()
class Session776Activity : MuseSessionActivity()
class Session777Activity : MuseSessionActivity()
class Session778Activity : MuseSessionActivity()
class Session779Activity : MuseSessionActivity()
class Session780Activity : MuseSessionActivity()
class Session781Activity : MuseSessionActivity()
class Session782Activity : MuseSessionActivity()
class Session783Activity : MuseSessionActivity()
class Session784Activity : MuseSessionActivity()
class Session785Activity : MuseSessionActivity()
class Session786Activity : MuseSessionActivity()
class Session787Activity : MuseSessionActivity()
class Session788Activity : MuseSessionActivity()
class Session789Activity : MuseSessionActivity()
class Session790Activity : MuseSessionActivity()
class Session791Activity : MuseSessionActivity()
class Session792Activity : MuseSessionActivity()
class Session793Activity : MuseSessionActivity()
class Session794Activity : MuseSessionActivity()
class Session795Activity : MuseSessionActivity()
class Session796Activity : MuseSessionActivity()
class Session797Activity : MuseSessionActivity()
class Session798Activity : MuseSessionActivity()
class Session799Activity : MuseSessionActivity()
class Session800Activity : MuseSessionActivity()
class Session801Activity : MuseSessionActivity()
class Session802Activity : MuseSessionActivity()
class Session803Activity : MuseSessionActivity()
class Session804Activity : MuseSessionActivity()
class Session805Activity : MuseSessionActivity()
class Session806Activity : MuseSessionActivity()
class Session807Activity : MuseSessionActivity()
class Session808Activity : MuseSessionActivity()
class Session809Activity : MuseSessionActivity()
class Session810Activity : MuseSessionActivity()
class Session811Activity : MuseSessionActivity()
class Session812Activity : MuseSessionActivity()
class Session813Activity : MuseSessionActivity()
class Session814Activity : MuseSessionActivity()
class Session815Activity : MuseSessionActivity()
class Session816Activity : MuseSessionActivity()
class Session817Activity : MuseSessionActivity()
class Session818Activity : MuseSessionActivity()
class Session819Activity : MuseSessionActivity()
class Session820Activity : MuseSessionActivity()
class Session821Activity : MuseSessionActivity()
class Session822Activity : MuseSessionActivity()
class Session823Activity : MuseSessionActivity()
class Session824Activity : MuseSessionActivity()
class Session825Activity : MuseSessionActivity()
class Session826Activity : MuseSessionActivity()
class Session827Activity : MuseSessionActivity()
class Session828Activity : MuseSessionActivity()
class Session829Activity : MuseSessionActivity()
class Session830Activity : MuseSessionActivity()
class Session831Activity : MuseSessionActivity()
class Session832Activity : MuseSessionActivity()
class Session833Activity : MuseSessionActivity()
class Session834Activity : MuseSessionActivity()
class Session835Activity : MuseSessionActivity()
class Session836Activity : MuseSessionActivity()
class Session837Activity : MuseSessionActivity()
class Session838Activity : MuseSessionActivity()
class Session839Activity : MuseSessionActivity()
class Session840Activity : MuseSessionActivity()
class Session841Activity : MuseSessionActivity()
class Session842Activity : MuseSessionActivity()
class Session843Activity : MuseSessionActivity()
class Session844Activity : MuseSessionActivity()
class Session845Activity : MuseSessionActivity()
class Session846Activity : MuseSessionActivity()
class Session847Activity : MuseSessionActivity()
class Session848Activity : MuseSessionActivity()
class Session849Activity : MuseSessionActivity()
class Session850Activity : MuseSessionActivity()
class Session851Activity : MuseSessionActivity()
class Session852Activity : MuseSessionActivity()
class Session853Activity : MuseSessionActivity()
class Session854Activity : MuseSessionActivity()
class Session855Activity : MuseSessionActivity()
class Session856Activity : MuseSessionActivity()
class Session857Activity : MuseSessionActivity()
class Session858Activity : MuseSessionActivity()
class Session859Activity : MuseSessionActivity()
class Session860Activity : MuseSessionActivity()
class Session861Activity : MuseSessionActivity()
class Session862Activity : MuseSessionActivity()
class Session863Activity : MuseSessionActivity()
class Session864Activity : MuseSessionActivity()
class Session865Activity : MuseSessionActivity()
class Session866Activity : MuseSessionActivity()
class Session867Activity : MuseSessionActivity()
class Session868Activity : MuseSessionActivity()
class Session869Activity : MuseSessionActivity()
class Session870Activity : MuseSessionActivity()
class Session871Activity : MuseSessionActivity()
class Session872Activity : MuseSessionActivity()
class Session873Activity : MuseSessionActivity()
class Session874Activity : MuseSessionActivity()
class Session875Activity : MuseSessionActivity()
class Session876Activity : MuseSessionActivity()
class Session877Activity : MuseSessionActivity()
class Session878Activity : MuseSessionActivity()
class Session879Activity : MuseSessionActivity()
class Session880Activity : MuseSessionActivity()
class Session881Activity : MuseSessionActivity()
class Session882Activity : MuseSessionActivity()
class Session883Activity : MuseSessionActivity()
class Session884Activity : MuseSessionActivity()
class Session885Activity : MuseSessionActivity()
class Session886Activity : MuseSessionActivity()
class Session887Activity : MuseSessionActivity()
class Session888Activity : MuseSessionActivity()
class Session889Activity : MuseSessionActivity()
class Session890Activity : MuseSessionActivity()
class Session891Activity : MuseSessionActivity()
class Session892Activity : MuseSessionActivity()
class Session893Activity : MuseSessionActivity()
class Session894Activity : MuseSessionActivity()
class Session895Activity : MuseSessionActivity()
class Session896Activity : MuseSessionActivity()
class Session897Activity : MuseSessionActivity()
class Session898Activity : MuseSessionActivity()
class Session899Activity : MuseSessionActivity()
class Session900Activity : MuseSessionActivity()
class Session901Activity : MuseSessionActivity()
class Session902Activity : MuseSessionActivity()
class Session903Activity : MuseSessionActivity()
class Session904Activity : MuseSessionActivity()
class Session905Activity : MuseSessionActivity()
class Session906Activity : MuseSessionActivity()
class Session907Activity : MuseSessionActivity()
class Session908Activity : MuseSessionActivity()
class Session909Activity : MuseSessionActivity()
class Session910Activity : MuseSessionActivity()
class Session911Activity : MuseSessionActivity()
class Session912Activity : MuseSessionActivity()
class Session913Activity : MuseSessionActivity()
class Session914Activity : MuseSessionActivity()
class Session915Activity : MuseSessionActivity()
class Session916Activity : MuseSessionActivity()
class Session917Activity : MuseSessionActivity()
class Session918Activity : MuseSessionActivity()
class Session919Activity : MuseSessionActivity()
class Session920Activity : MuseSessionActivity()
class Session921Activity : MuseSessionActivity()
class Session922Activity : MuseSessionActivity()
class Session923Activity : MuseSessionActivity()
class Session924Activity : MuseSessionActivity()
class Session925Activity : MuseSessionActivity()
class Session926Activity : MuseSessionActivity()
class Session927Activity : MuseSessionActivity()
class Session928Activity : MuseSessionActivity()
class Session929Activity : MuseSessionActivity()
class Session930Activity : MuseSessionActivity()
class Session931Activity : MuseSessionActivity()
class Session932Activity : MuseSessionActivity()
class Session933Activity : MuseSessionActivity()
class Session934Activity : MuseSessionActivity()
class Session935Activity : MuseSessionActivity()
class Session936Activity : MuseSessionActivity()
class Session937Activity : MuseSessionActivity()
class Session938Activity : MuseSessionActivity()
class Session939Activity : MuseSessionActivity()
class Session940Activity : MuseSessionActivity()
class Session941Activity : MuseSessionActivity()
class Session942Activity : MuseSessionActivity()
class Session943Activity : MuseSessionActivity()
class Session944Activity : MuseSessionActivity()
class Session945Activity : MuseSessionActivity()
class Session946Activity : MuseSessionActivity()
class Session947Activity : MuseSessionActivity()
class Session948Activity : MuseSessionActivity()
class Session949Activity : MuseSessionActivity()
class Session950Activity : MuseSessionActivity()
class Session951Activity : MuseSessionActivity()
class Session952Activity : MuseSessionActivity()
class Session953Activity : MuseSessionActivity()
class Session954Activity : MuseSessionActivity()
class Session955Activity : MuseSessionActivity()
class Session956Activity : MuseSessionActivity()
class Session957Activity : MuseSessionActivity()
class Session958Activity : MuseSessionActivity()
class Session959Activity : MuseSessionActivity()
class Session960Activity : MuseSessionActivity()
class Session961Activity : MuseSessionActivity()
class Session962Activity : MuseSessionActivity()
class Session963Activity : MuseSessionActivity()
class Session964Activity : MuseSessionActivity()
class Session965Activity : MuseSessionActivity()
class Session966Activity : MuseSessionActivity()
class Session967Activity : MuseSessionActivity()
class Session968Activity : MuseSessionActivity()
class Session969Activity : MuseSessionActivity()
class Session970Activity : MuseSessionActivity()
class Session971Activity : MuseSessionActivity()
class Session972Activity : MuseSessionActivity()
class Session973Activity : MuseSessionActivity()
class Session974Activity : MuseSessionActivity()
class Session975Activity : MuseSessionActivity()
class Session976Activity : MuseSessionActivity()
class Session977Activity : MuseSessionActivity()
class Session978Activity : MuseSessionActivity()
class Session979Activity : MuseSessionActivity()
class Session980Activity : MuseSessionActivity()
class Session981Activity : MuseSessionActivity()
class Session982Activity : MuseSessionActivity()
class Session983Activity : MuseSessionActivity()
class Session984Activity : MuseSessionActivity()
class Session985Activity : MuseSessionActivity()
class Session986Activity : MuseSessionActivity()
class Session987Activity : MuseSessionActivity()
class Session988Activity : MuseSessionActivity()
class Session989Activity : MuseSessionActivity()
class Session990Activity : MuseSessionActivity()
class Session991Activity : MuseSessionActivity()
class Session992Activity : MuseSessionActivity()
class Session993Activity : MuseSessionActivity()
class Session994Activity : MuseSessionActivity()
class Session995Activity : MuseSessionActivity()
class Session996Activity : MuseSessionActivity()
class Session997Activity : MuseSessionActivity()
class Session998Activity : MuseSessionActivity()
class Session999Activity : MuseSessionActivity()
class Session1000Activity : MuseSessionActivity()
