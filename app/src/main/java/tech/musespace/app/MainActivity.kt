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
import android.app.Dialog
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.File

/**
 * MuseSpace dashboard, rebuilt to the approved mockup: brand header
 * with a settings gear, search pill, story rail, filter chips, the
 * three summary boxes and detailed account cards (pin, remaining-
 * usage bar), with a fixed bottom dock holding the current session
 * bar and the Add Account button. Lives in the main process and
 * never creates a WebView. When the app lock is on, the dashboard is
 * shown blurred behind a lock prompt until the device credential
 * check succeeds; cancelling it closes the app.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var palette: Palette
    private var scale = 1f

    /** Copy for the language picked in Settings, refreshed per use. */
    private val s: Strings get() = Strings.of(this)

    /** Language the UI was built with; a change recreates the screen. */
    private var lang: String = SettingsPrefs.LANG_ID

    private lateinit var railContainer: LinearLayout
    private lateinit var chipsContainer: LinearLayout
    private lateinit var statsContainer: LinearLayout
    private lateinit var cardsContainer: LinearLayout
    private lateinit var sessionBar: LinearLayout

    /** Dashboard content (blurred while the app lock is engaged). */
    private lateinit var contentRoot: LinearLayout
    private lateinit var lockOverlay: LinearLayout
    private var lockEngaged = false

    /** Dashboard pull-to-refresh wrapper (v1.5.14). */
    private var swipeRefresh: SwipeRefreshLayout? = null

    /** The dashboard's one-at-a-time quota queue (v1.5.14). */
    private val quotaQueue = QuotaQueue()

    /** Slots with a dashboard-started quota check in flight
     *  (the queue's running slot, or a lone pill tap), mapped
     *  to when the check started. The checks run in the
     *  accounts' own processes and report only through the
     *  on-disk diagnostic records and meta, so the poll loop
     *  below watches those files for the finish. */
    private val quotaCheckingSince = LinkedHashMap<String, Long>()

    /**
     * Fixed width of the extra-tokens pill (v1.5.32): measured
     * once from the longest pill text in the current language
     * ("Extra tokens · 100% · 30B left" / "Token tambahan ·
     * 100% · Sisa 30B"), so every card's pill measures exactly
     * the same instead of following its own text length
     * (v1.5.31 measured 421 px vs 410 px on a 1080 px wide
     * screenshot). The Checking pill keeps wrap content.
     */
    private val extraTokensPillWidth: Int by lazy {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.semiBold(this@MainActivity)
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, ts(12f), resources.displayMetrics,
            )
        }
        val ref = s.extraTokensPill(100, "30B")
        paint.measureText(ref).toInt() + dp(22) + dp(4)
    }

    /** Slot whose session was just opened (v1.5.22): when the
     *  user comes back from it, onResume runs a quota check
     *  for that account alone, so a login done inside the
     *  session shows up on the card without tapping anything.
     *  Cleared on the first resume after the return. */
    private var openedSessionSlot: String? = null

    private val quotaHandler = Handler(Looper.getMainLooper())
    private val quotaPollRunnable = object : Runnable {
        override fun run() {
            pollQuotaChecks()
            if (quotaCheckingSince.isNotEmpty()) {
                quotaHandler.postDelayed(this, QUOTA_POLL_MS)
            }
        }
    }

    /** Update banner (v1.5.7): hidden unless [UpdateChecker]
     *  found a newer release and it was not dismissed. */
    private lateinit var updateBanner: LinearLayout
    private lateinit var updateBannerLabel: TextView

    private var filter = FILTER_ALL
    private var query = ""

    /** Accent the dashboard was built with; a change made on
     *  the Theme page rebuilds the screen on return (v1.5.17). */
    private var builtAccent: String = ""

    /** Label filter (v1.5.17): the label whose accounts the
     *  card list is narrowed to, or null for no label filter.
     *  Combines with the status [filter] above. */
    private var labelFilter: String? = null

    /** Bulk selection mode (v1.5.17): entered from the account
     *  sheet's Select item; while on, card taps toggle the
     *  selection instead of opening accounts. */
    private var selectionMode = false
    private val selectedSlots = LinkedHashSet<String>()
    private lateinit var dashboardTitle: TextView
    private lateinit var dashboardSubtitle: TextView
    private lateinit var selectAllButton: TextView
    private lateinit var privacyChip: TextView
    private lateinit var selectionBar: LinearLayout

    /** Per-account lock gate (v1.5.17): the overlay shown when
     *  a locked account is opened, and the slots this process
     *  has already unlocked (the gate asks once per slot per
     *  app session, like the app lock asks once per process). */
    private lateinit var accountLockOverlay: LinearLayout
    private lateinit var accountLockAvatar: FrameLayout
    private lateinit var accountLockName: TextView
    private var pendingLockSlot: String? = null
    private val unlockedSlots = HashSet<String>()

    private val accountUnlockLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val slot = pendingLockSlot
            pendingLockSlot = null
            accountLockOverlay.visibility = View.GONE
            updateLockStatusBar()
            if (result.resultCode == RESULT_OK && slot != null) {
                unlockedSlots.add(slot)
                doOpenAccount(slot)
            }
            // Cancelled: the gate simply closes; the dashboard
            // stays (unlike the app lock, whose cancel exits).
        }

    /** Slot waiting for a photo pick (change-photo), or null when the
     *  pick belongs to the add-account dialog. */
    private var pendingPhotoSlot: String? = null
    private var pendingAddBitmap: Bitmap? = null
    private var addPhotoPreview: ImageView? = null
    private var addPhotoPlus: ImageView? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val unlockLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                appUnlocked = true
                disengageLock()
            } else {
                // Cancelled or failed: the app closes itself rather
                // than sitting on the blurred lock screen.
                finish()
            }
        }

    private val pickPhotoLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) {
                pendingPhotoSlot = null
                return@registerForActivityResult
            }
            val bitmap = loadPickedBitmap(uri)
            if (bitmap == null) {
                pendingPhotoSlot = null
                toast(s.toastPhotoUnreadable)
                return@registerForActivityResult
            }
            val slot = pendingPhotoSlot
            if (slot != null) {
                pendingPhotoSlot = null
                AccountPhotos.save(this, slot, bitmap)
                refreshAll()
                toast(s.toastPhotoUpdated)
            } else {
                pendingAddBitmap = bitmap
                addPhotoPreview?.apply {
                    visibility = View.VISIBLE
                    setImageBitmap(Ui.circleBitmap(bitmap, dp(64)))
                }
                addPhotoPlus?.visibility = View.GONE
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1.6.0: dashboard lama tidak boleh tampil lagi. Semua
        // jalan masuk dialihkan ke shell UI baru.
        startActivity(Intent(this, FinalUiActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        finish()
        return
        // Edge-to-edge: the palette fills the whole window and the
        // system-bar insets (applied in buildUi) keep content clear
        // of the status bar and gesture bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        palette = Palette.of(this)
        // Dark status bar icons in light mode (v1.5.26): the
        // dashboard background is light, so the time and system
        // icons stay readable. The lock screen keeps its own
        // rule in updateLockStatusBar (same value in both
        // modes: dark icons in day mode, light at night).
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night
        // v1.5.29: first-install language (owner's order): must
        // run before language() is read below, so a fresh install
        // starts in English.
        SettingsPrefs.ensureFirstInstallLanguage(this)
        scale = SettingsPrefs.textScale(this)
        lang = SettingsPrefs.language(this)
        builtAccent = SettingsPrefs.accent(this)
        NotificationHelper.ensureChannel(this)
        // One-time dummy-account cleanups: v1.5.4 removed most
        // seeded dummies on upgrade; v1.5.28 removes the rest
        // (every DEMO_NAMES account without a WebView profile).
        // Seeding is OFF since v1.5.28: a fresh install starts
        // empty instead of shipping 100 sample accounts.
        DummyCleanup.runOnceAfterUpgrade(this)
        DummyCleanupFinal.runOnce(this)
        buildUi()
        // First-open guide (v1.5.17): shown exactly once, over
        // the freshly built dashboard, until its seen flag is
        // set by finishing or skipping it.
        if (!SettingsPrefs.isOnboardingSeen(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        askNotificationPermissionOnce()
        UnreadScheduler.scheduleAll(this)
        maybeEngageLock()
        // One update check per app session (v1.5.7): silent on
        // any failure; the banner appears only if a newer
        // release turns up.
        UpdateChecker.checkOnce(this) {
            if (!isDestroyed) refreshUpdateBanner()
        }
    }

    override fun onResume() {
        super.onResume()
        // Colours follow the (possibly just changed) theme.
        palette = Palette.of(this)
        if (SettingsPrefs.language(this) != lang) {
            recreate()
            return
        }
        if (SettingsPrefs.accent(this) != builtAccent) {
            recreate()
            return
        }
        val newScale = SettingsPrefs.textScale(this)
        if (newScale != scale) {
            scale = newScale
            recreate()
            return
        }
        refreshAll()
        refreshUpdateBanner()
        // v1.5.36: the two reminder checks, so a missed daily
        // alarm still lands on the next dashboard open.
        ResetNotify.checkNow(this)
        SessionReminder.checkNow(this)
        // v1.5.22: back from a session, check just that account
        // (a login done inside it is detected with no tap).
        // A check started here also keeps the full auto queue
        // below from re-running the whole list.
        // Rebuild: resume/open only repairs the daily alarm.
        // Login proof starts its own targeted refresh.
        RefreshCoordinator.ensureScheduled(this)
    }

    override fun onDestroy() {
        quotaHandler.removeCallbacks(quotaPollRunnable)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // v1.5.32: the top padding moved to the pinned header
            // below; the title row's own 22dp top margin is the
            // gap under the header.
            setPadding(dp(20), 0, dp(20), dp(16))
        }
        // The dashboard title row: in bulk selection mode
        // (v1.5.17) the title becomes the selected count and
        // the Select all button appears on its right; the
        // subtitle hides for the duration.
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(22), 0, 0)
        }
        dashboardTitle = TextView(this).apply {
            text = s.dashboardTitle
            textSize = ts(24f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.text)
            letterSpacing = -0.02f
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        titleRow.addView(dashboardTitle)
        selectAllButton = TextView(this).apply {
            text = s.selectAllLabel
            textSize = ts(13.5f)
            typeface = Fonts.bold(this@MainActivity)
            setTextColor(palette.iconBlue)
            background = Ui.rounded(palette.iconBoxBg, 99f, this@MainActivity)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            visibility = View.GONE
            onTap {
                selectedSlots.clear()
                rows().forEach { selectedSlots.add(it.slotId) }
                updateSelectionChrome()
                refreshCards()
            }
        }
        titleRow.addView(selectAllButton)
        content.addView(titleRow)
        dashboardSubtitle = TextView(this).apply {
            text = s.dashboardSubtitle
            textSize = ts(14f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(5), 0, 0)
        }
        content.addView(dashboardSubtitle)
        updateBanner = buildUpdateBanner()
        content.addView(updateBanner)
        content.addView(searchPill())

        railContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val railScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(16), 0, 0) }
            addView(railContainer)
        }
        content.addView(railScroll)

        chipsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        // The chip row scrolls sideways since v1.5.17: the
        // label chips join the status chips here, and the row
        // can outgrow the screen width.
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) }
            addView(chipsContainer)
        }
        content.addView(chipsScroll)
        // Privacy mode marker (v1.5.17): visible only while
        // privacy mode is on.
        privacyChip = TextView(this).apply {
            text = s.privacyModeChip
            textSize = ts(11f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.iconBlue)
            background = Ui.rounded(palette.iconBoxBg, 99f, this@MainActivity)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(10), 0, 0) }
            visibility = if (SettingsPrefs.isPrivacyMode(this@MainActivity)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        content.addView(privacyChip)

        statsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) }
        }
        content.addView(statsContainer)

        cardsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) }
        }
        content.addView(cardsContainer)

        val scroll = ScrollView(this).apply {
            addView(content)
        }
        // Pull-to-refresh (v1.5.14): pulling the dashboard down
        // runs the quota queue again, the same one opening the
        // app starts. The spinner stays up until the queue
        // drains (see pollQuotaChecks).
        val swipe = SwipeRefreshLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            setColorSchemeColors(palette.accent)
            isEnabled = false
            addView(scroll)
            setOnRefreshListener { isRefreshing = false }
        }
        swipeRefresh = swipe
        // v1.5.32: the brand header is pinned above the scroll
        // content, so it stays visible while the dashboard
        // scrolls. No divider under it, per the owner's order.
        // The update banner stays inside the scroll content.
        root.addView(brandRow().apply {
            setPadding(dp(20), dp(22), dp(20), 0)
            setBackgroundColor(palette.bg)
        })
        root.addView(swipe)
        selectionBar = buildSelectionBar()
        root.addView(selectionBar)
        root.addView(dock())
        contentRoot = root
        Ui.applySystemBarInsets(root)

        val frame = FrameLayout(this).apply {
            setBackgroundColor(palette.bg)
            addView(root)
        }
        lockOverlay = buildLockOverlay()
        lockOverlay.visibility = View.GONE
        frame.addView(lockOverlay)
        accountLockOverlay = buildAccountLockOverlay()
        accountLockOverlay.visibility = View.GONE
        frame.addView(accountLockOverlay)
        setContentView(frame)
    }

    /**
     * The slim update banner (v1.5.7), sitting under the header:
     * the new version's line, an Update pill that opens the
     * release page in the browser, and a close icon that hides
     * the banner for that version for the rest of the session.
     * It starts hidden; [refreshUpdateBanner] shows it only when
     * the session's update check found something newer.
     */
    private fun buildUpdateBanner(): LinearLayout {
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(palette.iconBoxBg, 14f, this@MainActivity)
            setPadding(dp(14), dp(9), dp(8), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(14), 0, 0) }
            visibility = View.GONE
        }
        updateBannerLabel = TextView(this).apply {
            textSize = ts(13.5f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.text)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            onTap { openLatestRelease() }
        }
        banner.addView(updateBannerLabel)
        val button = TextView(this).apply {
            text = s.updateButtonLabel
            textSize = ts(13f)
            typeface = Fonts.extraBold(this@MainActivity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.rounded(palette.accent, 99f, this@MainActivity)
            setPadding(dp(16), dp(7), dp(16), dp(7))
            onTap { openLatestRelease() }
        }
        banner.addView(button)
        val close = Ui.icon(this, R.drawable.ic_close, palette.textSecondary, 18)
        close.layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            .apply { setMargins(dp(4), 0, 0, 0) }
        close.setPadding(dp(6), dp(6), dp(6), dp(6))
        close.onTap {
            UpdateChecker.dismissedVersion = UpdateChecker.latestVersion
            updateBanner.visibility = View.GONE
        }
        banner.addView(close)
        return banner
    }

    /** Shows or hides the update banner from the check result. */
    private fun refreshUpdateBanner() {
        if (!::updateBanner.isInitialized) return
        val latest = UpdateChecker.latestVersion
        val show = latest != null &&
            UpdateChecker.updateAvailable(BuildConfig.VERSION_NAME) &&
            UpdateChecker.dismissedVersion != latest
        if (show) {
            updateBannerLabel.text = s.updateBannerText(latest!!)
            updateBanner.visibility = View.VISIBLE
        } else {
            updateBanner.visibility = View.GONE
        }
    }

    /** Opens the latest release page in the browser. */
    private fun openLatestRelease() {
        val url = UpdateChecker.latestUrl ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            // No browser or a bad URL: the banner simply stays.
        }
    }

    /**
     * The locked screen (redesigned in v1.5.18, the owner's
     * variant 1): a full-screen soft blue gradient with the
     * app logo large near the top, the locked title and its
     * line under it, and a full-width unlock button with a
     * fingerprint icon at the bottom. The dashboard stays
     * mounted underneath but blurred beyond reading.
     * Unlocking runs the device credential flow; cancelling it
     * finishes the activity (see unlockLauncher).
     */
    private fun buildLockOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (palette.night) {
                    intArrayOf(
                        Palette.rgb(0x0D, 0x1B, 0x30), palette.bg,
                    )
                } else {
                    intArrayOf(
                        Palette.rgb(0xEA, 0xF3, 0xFE),
                        Palette.rgb(0xF8, 0xF9, 0xFE),
                    )
                },
            )
            setPadding(dp(40), dp(0), dp(40), dp(28))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isClickable = true
        }
        // The logo block floats toward the vertical centre
        // (v1.5.24): the free space above it takes 43% and the
        // free space below it 57%, so the block's centre lands
        // around 42-45% of the screen height while the unlock
        // button stays pinned to the bottom with a 28dp margin.
        overlay.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.43f,
            )
        })
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(
                    view: View,
                    outline: android.graphics.Outline,
                ) {
                    outline.setRoundRect(
                        0, 0, view.width, view.height, dp(20).toFloat(),
                    )
                }
            }
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
        }
        overlay.addView(logo)
        overlay.addView(TextView(this).apply {
            text = s.lockTitle
            textSize = ts(19f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        })
        overlay.addView(TextView(this).apply {
            text = s.lockSubtitle
            textSize = ts(13.5f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        })
        overlay.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.57f,
            )
        })
        // Fingerprint icon + text centred as one unit (v1.5.28):
        // a compound drawable on a MATCH_PARENT TextView does NOT
        // centre with the text: Android pins the drawable to the
        // left edge and centres only the text in the space left
        // over, which is why the icon sat in the far-left corner
        // while the label sat centred (v1.5.24 comment was wrong).
        // A horizontal LinearLayout with gravity CENTER keeps the
        // icon glued to the left of the text and centres the pair.
        // v1.5.27: the icon is the official Material fingerprint,
        // 24dp with a 6dp gap (variant A).
        val unlock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.accent, 16f, this@MainActivity)
            setPadding(0, dp(15), 0, dp(15))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(
                    ContextCompat.getDrawable(
                        this@MainActivity, R.drawable.ic_fingerprint,
                    )!!.mutate().apply { setTint(Color.WHITE) },
                )
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            addView(View(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(6), dp(1))
            })
            addView(TextView(this@MainActivity).apply {
                text = s.unlockLabel
                textSize = ts(15f)
                typeface = Fonts.bold(this@MainActivity)
                setTextColor(Color.WHITE)
            })
            onTap { launchUnlock() }
        }
        overlay.addView(unlock)
        Ui.applySystemBarInsets(overlay)
        return overlay
    }

    /**
     * Status-bar icons while a lock screen is up (v1.5.24): the
     * app lock overlay and the per-account gate sit on a light
     * blue gradient / light background in day mode, so the
     * system icons (time, signal, battery) must be dark to stay
     * readable. In night mode they stay light.
     *
     * v1.5.26: the dashboard itself now uses the same rule (see
     * onCreate), so this re-applies it at every lock transition
     * instead of the old light-icons default. The lock screen
     * is unchanged by that: while a lock is up the icons are
     * dark in day mode and light at night, exactly as before.
     */
    private fun updateLockStatusBar() {
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night
    }

    private fun maybeEngageLock() {
        if (appUnlocked || !SettingsPrefs.isAppLock(this)) return
        val keyguard = getSystemService(KeyguardManager::class.java) ?: return
        if (!keyguard.isDeviceSecure) return
        lockEngaged = true
        lockOverlay.visibility = View.VISIBLE
        updateLockStatusBar()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            contentRoot.setRenderEffect(
                RenderEffect.createBlurEffect(16f, 16f, Shader.TileMode.CLAMP),
            )
        } else {
            // No RenderEffect before API 31: dim the content behind
            // the overlay scrim so nothing stays readable.
            contentRoot.alpha = 0.15f
        }
        contentRoot.post { launchUnlock() }
    }

    private fun launchUnlock() {
        val keyguard = getSystemService(KeyguardManager::class.java) ?: run {
            appUnlocked = true
            disengageLock()
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            s.lockTitle,
            s.lockSubtitle,
        )
        if (intent == null) {
            // No lock UI available; do not strand the user outside.
            appUnlocked = true
            disengageLock()
            return
        }
        try {
            unlockLauncher.launch(intent)
        } catch (_: Exception) {
            appUnlocked = true
            disengageLock()
        }
    }

    private fun disengageLock() {
        if (!lockEngaged) return
        lockEngaged = false
        lockOverlay.visibility = View.GONE
        updateLockStatusBar()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            contentRoot.setRenderEffect(null)
        } else {
            contentRoot.alpha = 1f
        }
        RefreshCoordinator.ensureScheduled(this)
    }

    private fun brandRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        row.addView(mark)
        val name = TextView(this).apply {
            text = "MuseSpace"
            textSize = ts(17f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.text)
            letterSpacing = -0.02f
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(name)
        // Privacy mode toggle (v1.5.17): masks the quota
        // figures on the dashboard while on.
        val privacyOn = SettingsPrefs.isPrivacyMode(this)
        val eye = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.card)
                setStroke(dp(1), palette.border)
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                .apply { setMargins(0, 0, dp(9), 0) }
            onTap {
                val next = !SettingsPrefs.isPrivacyMode(this@MainActivity)
                SettingsPrefs.setPrivacyMode(this@MainActivity, next)
                privacyChip.visibility = if (next) View.VISIBLE else View.GONE
                recreate()
            }
        }
        val eyeIcon = Ui.icon(
            this,
            if (privacyOn) R.drawable.ic_eye_off else R.drawable.ic_eye,
            palette.gearIcon, 20,
        )
        eyeIcon.layoutParams = FrameLayout.LayoutParams(
            dp(20), dp(20), Gravity.CENTER,
        )
        eye.addView(eyeIcon)
        row.addView(eye)
        val gear = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.card)
                setStroke(dp(1), palette.border)
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            onTap {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
            }
        }
        val gearIcon = Ui.icon(this, R.drawable.ic_gear, palette.gearIcon, 20)
        gearIcon.layoutParams = FrameLayout.LayoutParams(
            dp(20), dp(20), Gravity.CENTER,
        )
        gear.addView(gearIcon)
        row.addView(gear)
        return row
    }

    private fun searchPill(): View {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(palette.searchBg, 99f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50),
            ).apply { setMargins(0, dp(18), 0, 0) }
            setPadding(dp(18), 0, dp(18), 0)
        }
        pill.addView(Ui.icon(this, R.drawable.ic_search, palette.textFaint, 19))
        val input = EditText(this).apply {
            hint = s.searchHint
            textSize = ts(14.5f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.text)
            setHintTextColor(palette.textFaint)
            setBackgroundColor(Color.TRANSPARENT)
            isSingleLine = true
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            )
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim().orEmpty()
                    refreshRail(rows())
                    refreshCards()
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        pill.addView(input)
        return pill
    }

    private fun dock(): View {
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, palette.bg, palette.bg),
            )
            setPadding(dp(20), dp(26), dp(20), dp(20))
        }
        sessionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.cardDrawable(this@MainActivity, 16f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        dock.addView(sessionBar)

        val add = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.accent, 14f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56),
            ).apply { setMargins(0, dp(12), 0, 0) }
            onTap { showAddDialog() }
        }
        add.addView(Ui.icon(this, R.drawable.ic_plus, Color.WHITE, 19))
        val addLabel = TextView(this).apply {
            text = s.addAccount
            textSize = ts(16f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        }
        add.addView(addLabel)
        dock.addView(add)
        return dock
    }

    // ------------------------------------------------------------- refresh

    private data class Row(
        val slotId: String,
        val name: String,
        val meta: AccountMeta,
        val status: AccountStatus,
    )

    private fun rows(): List<Row> {
        val all = AccountStore.load(this).map { (slotId, name) ->
            Row(
                slotId, name,
                AccountMetaStore.get(this, slotId),
                AccountMetaStore.statusOf(this, slotId),
            )
        }
        // Automatic order (v1.5.8, owner's spec): pinned accounts
        // first; inside each group the fullest weekly limit comes
        // first (the account that needs attention most), accounts
        // without a weekly figure after those with one, and the
        // name (ascending) settles the rest. The story rail uses
        // the same list, so it follows the same order.
        return all.sortedWith(
            compareByDescending<Row> { it.meta.pinned }
                .thenByDescending { it.meta.usageUsedPct != null }
                .thenByDescending { it.meta.usageUsedPct ?: Double.MIN_VALUE }
                .thenBy { it.name.lowercase() },
        )
    }

    private fun refreshAll() {
        if (!::cardsContainer.isInitialized) return
        val all = rows()
        refreshRail(all)
        refreshChips()
        refreshStats(all)
        refreshCards(all)
        refreshSessionBar(all)
    }

    private fun refreshRail(all: List<Row>) {
        railContainer.removeAllViews()
        // The story rail follows the same search query as the cards.
        val visible = if (query.isEmpty()) {
            all
        } else {
            all.filter { it.name.contains(query, ignoreCase = true) }
        }
        visible.forEachIndexed { index, row ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { if (index > 0) setMargins(dp(4), 0, 0, 0) }
                onTap { openAccount(row.slotId) }
            }
            // Story rail ring rule (v1.5.4, owner's order): the
            // green ring marks awake, active accounts only.
            // Sleeping accounts get no ring at all; accounts that
            // are not signed in keep the gray ring they have
            // always had. The wrapper keeps its size and padding
            // either way, so the rail layout does not move.
            val ringWrap = FrameLayout(this).apply {
                if (row.status != AccountStatus.SLEEPING) {
                    val ringColor = if (row.status == AccountStatus.ACTIVE) {
                        Palette.GREEN
                    } else {
                        palette.ringGray
                    }
                    background = Ui.ring(ringColor, 3, this@MainActivity)
                }
                layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
                setPadding(dp(4), dp(4), dp(4), dp(4))
                clipChildren = false
            }
            ringWrap.addView(avatarView(row, 50))
            item.addView(ringWrap)
            item.addView(TextView(this).apply {
                text = row.name
                textSize = ts(11f)
                typeface = Fonts.regular(this@MainActivity)
                setTextColor(palette.storyName)
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            })
            railContainer.addView(item)
        }
    }

    private fun refreshChips() {
        chipsContainer.removeAllViews()
        var chipIndex = 0
        fun chipMargin(): LinearLayout.LayoutParams =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { if (chipIndex++ > 0) setMargins(dp(8), 0, 0, 0) }
        val defs = listOf(
            FILTER_ALL to s.chipAll,
            FILTER_FAVORITE to s.chipPinned,
            FILTER_SLEEPING to s.chipSleeping,
        )
        defs.forEach { (key, label) ->
            val selected = filter == key &&
                (key != FILTER_ALL || labelFilter == null)
            val chip = TextView(this).apply {
                text = label
                textSize = ts(13f)
                typeface = Fonts.bold(this@MainActivity)
                setTextColor(if (selected) Color.WHITE else palette.chipText)
                background = Ui.rounded(
                    if (selected) palette.accent else palette.chipBg,
                    99f, this@MainActivity,
                )
                setPadding(dp(13), dp(9), dp(13), dp(9))
                layoutParams = chipMargin()
                onTap {
                    filter = key
                    if (key == FILTER_ALL) labelFilter = null
                    refreshChips()
                    refreshCards()
                }
            }
            chipsContainer.addView(chip)
        }
        // Label filter chip (v1.5.21; dialog since v1.5.22): a
        // single chip at the end of the filter row opens a
        // dialog with every label. Without a label filter it
        // reads "Label" with a down chevron; with one active it
        // shows that label's dot and name on the accent fill,
        // like the other selected chips. Labels are created from
        // the account label dialog, not from this row any more.
        val labelChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val active = labelFilter != null
            background = if (active) {
                Ui.rounded(palette.accent, 99f, this@MainActivity)
            } else {
                Ui.roundedOutline(
                    palette.chipBg, palette.accent, 99f, this@MainActivity,
                )
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = chipMargin()
            onTap { showLabelFilterDialog() }
        }
        if (labelFilter != null) {
            labelChip.addView(View(this).apply {
                background = Ui.circle(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8))
            })
        }
        labelChip.addView(TextView(this).apply {
            text = labelFilter ?: s.labelMenuLabel
            textSize = ts(13f)
            typeface = Fonts.bold(this@MainActivity)
            setTextColor(if (labelFilter != null) Color.WHITE else palette.iconBlue)
            setPadding(if (labelFilter != null) dp(7) else 0, 0, dp(6), 0)
        })
        labelChip.addView(Ui.icon(
            this,
            R.drawable.ic_chev,
            if (labelFilter != null) Color.WHITE else palette.iconBlue,
            13,
        ).apply { rotation = 90f })
        chipsContainer.addView(labelChip)
    }

    /** The label filter dialog (v1.5.22): the v1.5.21 popup is
     *  gone. Its width followed the small Label chip, so label
     *  names wrapped letter by letter. The same list now opens
     *  as a dialog, like the "Label akun" dialog: "All labels"
     *  first, then every label with its coloured dot. The
     *  active row wears the filled-circle check; picking a row
     *  filters the card list, picking "All labels" clears the
     *  label filter. The status filter is untouched. */
    private fun showLabelFilterDialog() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        lateinit var handle: ThemedDialogs.Handle
        fun row(
            text: String,
            dotColor: Int?,
            selected: Boolean,
            onPick: () -> Unit,
        ) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (selected) {
                    background = Ui.rounded(
                        palette.iconBoxBg, 12f, this@MainActivity,
                    )
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(6)) }
                onTap {
                    handle.dismiss()
                    onPick()
                }
            }
            if (dotColor != null) {
                item.addView(View(this).apply {
                    background = Ui.circle(dotColor)
                    layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
                })
            }
            item.addView(TextView(this).apply {
                this.text = text
                textSize = ts(15f)
                typeface = Fonts.semiBold(this@MainActivity)
                setTextColor(palette.text)
                setPadding(if (dotColor != null) dp(11) else 0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            })
            if (selected) {
                item.addView(Ui.checkCircle(this, palette, 20))
            }
            column.addView(item)
        }
        row(s.labelAllLabels, null, labelFilter == null) {
            labelFilter = null
            refreshChips()
            refreshCards()
        }
        LabelStore.all(this).forEach { label ->
            row(label, Accents.labelColor(label), labelFilter == label) {
                labelFilter = label
                refreshChips()
                refreshCards()
            }
        }
        handle = ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.labelMenuLabel,
            content = column,
            primaryLabel = s.closeLabel,
            onPrimary = {},
        )
    }

    private fun refreshStats(all: List<Row>) {
        statsContainer.removeAllViews()
        val activeCount = all.count { it.status == AccountStatus.ACTIVE }
        val lowCount = all.count { row ->
            val usage = row.meta.usage
            // Only real readings count: an unconfirmed (sample)
            // percentage must not flag an account as running low.
            row.meta.usageConfirmed &&
                usage != null && usage <= LOW_USAGE_THRESHOLD &&
                row.status != AccountStatus.NOT_LOGGED_IN
        }
        val defs = listOf(
            Triple(all.size.toString(), s.statSaved, palette.text),
            Triple(activeCount.toString(), s.statActive, palette.accent),
            Triple(lowCount.toString(), s.statLow, Palette.ORANGE),
        )
        defs.forEachIndexed { index, (value, label, color) ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = palette.cardDrawable(this@MainActivity, 16f)
                setPadding(dp(13), dp(11), dp(13), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { if (index > 0) setMargins(dp(8), 0, 0, 0) }
            }
            box.addView(TextView(this).apply {
                text = value
                textSize = ts(19f)
                typeface = Fonts.extraBold(this@MainActivity)
                setTextColor(color)
            })
            box.addView(TextView(this).apply {
                text = label
                textSize = ts(10.5f)
                typeface = Fonts.semiBold(this@MainActivity)
                setTextColor(palette.textSecondary)
                setPadding(0, dp(2), 0, 0)
            })
            statsContainer.addView(box)
        }
    }

    private fun refreshCards(all: List<Row> = rows()) {
        if (!::cardsContainer.isInitialized) return
        cardsContainer.removeAllViews()
        if (selectionMode) {
            // Slots deleted elsewhere drop out of the selection.
            val existing = all.map { it.slotId }.toHashSet()
            if (selectedSlots.retainAll(existing)) updateSelectionChrome()
        }
        val visible = all.filter { row ->
            val matchesFilter = when (filter) {
                FILTER_FAVORITE -> row.meta.pinned
                FILTER_SLEEPING -> row.status == AccountStatus.SLEEPING
                else -> true
            }
            val matchesLabel = labelFilter == null ||
                row.meta.label == labelFilter
            val matchesQuery = query.isEmpty() ||
                row.name.contains(query, ignoreCase = true)
            matchesFilter && matchesLabel && matchesQuery
        }
        if (visible.isEmpty()) {
            cardsContainer.addView(TextView(this).apply {
                text = if (all.isEmpty()) s.emptyNoAccounts else s.emptyNoMatch
                textSize = ts(14f)
                typeface = Fonts.regular(this@MainActivity)
                gravity = Gravity.CENTER
                setTextColor(palette.textSecondary)
                setPadding(dp(24), dp(30), dp(24), dp(24))
            })
            return
        }
        visible.forEach { row -> cardsContainer.addView(accountCard(row)) }
    }

    private fun refreshSessionBar(all: List<Row>) {
        sessionBar.removeAllViews()
        val current = all.firstOrNull {
            it.slotId == AccountMetaStore.lastOpened(this)
        } ?: all.firstOrNull()
        if (current == null) {
            sessionBar.visibility = View.GONE
            return
        }
        sessionBar.visibility = View.VISIBLE
        sessionBar.addView(avatarView(current, 36))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(this).apply {
            text = current.name
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.text)
            isSingleLine = true
        })
        texts.addView(TextView(this).apply {
            text = s.openNow
            textSize = ts(12f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(2), 0, 0)
        })
        sessionBar.addView(texts)
        val ganti = TextView(this).apply {
            text = s.switchLabel
            textSize = ts(13f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.gantiBlue)
            background = Ui.rounded(palette.btnLightBg, 99f, this@MainActivity)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            onTap { showSwitcherSheet(current.slotId) }
        }
        sessionBar.addView(ganti)
        sessionBar.onTap { openAccount(current.slotId) }
    }

    // ------------------------------------------------------------ card bits

    /** Circular avatar: user photo, bundled dummy photo, or initial. */
    private fun avatarView(row: Row, sizeDp: Int): View {
        val bitmap = AccountPhotos.bitmap(this, row.slotId, row.meta)
        val desaturate = row.status == AccountStatus.SLEEPING
        return if (bitmap != null) {
            ImageView(this).apply {
                setImageBitmap(Ui.circleBitmap(bitmap, dp(sizeDp)))
                layoutParams = ViewGroup.LayoutParams(dp(sizeDp), dp(sizeDp))
                if (desaturate) {
                    colorFilter = ColorMatrixColorFilter(
                        ColorMatrix().apply { setSaturation(0.45f) },
                    )
                }
            }
        } else {
            TextView(this).apply {
                text = row.name.trim().firstOrNull()?.uppercase() ?: "?"
                textSize = sizeDp * 0.42f
                typeface = Fonts.semiBold(this@MainActivity)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                val color = row.meta.initialColor
                    ?: AccountColors.forSlot(row.slotId)
                background = Ui.circle(
                    if (desaturate) blendWithGray(color) else color,
                )
                layoutParams = ViewGroup.LayoutParams(dp(sizeDp), dp(sizeDp))
            }
        }
    }

    private fun blendWithGray(color: Int): Int {
        val gray = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
        fun mix(channel: Int) = (channel * 0.55f + gray * 0.45f).toInt()
        return Color.rgb(mix(Color.red(color)), mix(Color.green(color)), mix(Color.blue(color)))
    }

    /**
     * The detailed account card (v1.5.8; final design in
     * v1.5.18, approved mockup dashboard-final): three compact
     * rows in both themes.
     *
     * Row 1: avatar 46dp (with the live dot for active accounts
     * and the moon badge for sleeping ones), the bold name with
     * the small plan badge under it (and the label chip beside
     * the badge when the account has one), then three small
     * outline action icons on the right: open the session, the
     * pin toggle (accent while pinned), and the overflow menu
     * (rename, photo, sleep/wake, delete).
     *
     * Row 2: the weekly-limit bar across the full width and the
     * weekly used percentage, bold in the accent colour, on the
     * right. Row 3: the weekly reset line and the extra-tokens
     * pill; tapping the pill runs a quota check for this account
     * only (see [startQuotaCheckFromCard]).
     *
     * Accounts without a confirmed reading show a single muted
     * "not read yet" line instead of rows 2 and 3 - no invented
     * numbers, exactly like before; accounts that never signed in
     * keep their sign-in hint line.
     */
    private fun accountCard(row: Row): View {
        val sleeping = row.status == AccountStatus.SLEEPING
        val isSelected = selectionMode && row.slotId in selectedSlots
        // The card opened most recently (v1.5.34): it wears the
        // accent frame, like a selected card, so it stands out
        // in the list. In selection mode the frame belongs to
        // the selection, so the highlight stays off there.
        val isLastOpened = !selectionMode &&
            AccountMetaStore.lastOpened(this) == row.slotId
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (isSelected || isLastOpened) {
                // Selected cards (v1.5.17) keep the card fill and
                // take an accent frame instead of the hairline.
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(palette.card)
                    setStroke(dp(2), palette.accent)
                }
            } else {
                palette.cardDrawable(this@MainActivity, 16f)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(10)) }
            onTap {
                if (selectionMode) toggleSelected(row.slotId)
                else openAccount(row.slotId)
            }
            setOnLongClickListener {
                if (selectionMode) {
                    toggleSelected(row.slotId)
                } else {
                    showAccountSheet(row)
                }
                true
            }
        }
        card.addView(cardTitleRow(row, sleeping))
        card.addView(lastOpenedBadgeRow(row, isLastOpened))
        val checking = quotaCheckingSince.containsKey(row.slotId)
        when {
            row.status == AccountStatus.NOT_LOGGED_IN -> {
                card.addView(mutedCardLine(s.signInToTrack))
            }
            checking && !row.meta.usageConfirmed -> {
                // A first read is on its way (v1.5.14): the card
                // says so instead of sitting on "not read yet"
                // until the toast arrives.
                card.addView(mutedCardLine(s.checkingLabel))
            }
            row.meta.sessionEnded -> {
                // The last check found this account signed out:
                // since v1.5.17 the card shows the pink
                // session-ended banner instead of the muted
                // line, still replacing the quota rows until a
                // later successful check clears the marker.
                card.addView(sessionEndedBanner())
            }
            !row.meta.usageConfirmed -> {
                card.addView(mutedCardLine(s.notReadYet))
            }
            else -> {
                card.addView(quotaBarRow(row.meta))
                card.addView(resetRow(row))
            }
        }
        return card
    }

    /**
     * The "last opened" badge row (v1.5.34): one pill under
     * the title row on every card, showing when the account
     * was last opened ("Terakhir dibuka • 10:42" today,
     * "Kemarin • 10:42" yesterday, "9 Des • 10:42" older,
     * "Belum pernah dibuka" when never opened). The card
     * opened most recently wears the accent tint and accent
     * text; the rest wear the muted chip colours. The row
     * sits above the quota rows, so the label, pin, quota
     * bar, reset line and extra-tokens pill are untouched.
     */
    private fun lastOpenedBadgeRow(row: Row, isLastOpened: Boolean): View {
        val pill = TextView(this).apply {
            text = AccountMetaStore.lastOpenedBadge(this@MainActivity, row.meta)
            textSize = ts(12f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(
                if (isLastOpened) palette.iconBlue else palette.textSecondary,
            )
            background = Ui.rounded(
                if (isLastOpened) palette.iconBoxBg else palette.chipBg,
                99f, this@MainActivity,
            )
            setPadding(dp(9), dp(4), dp(9), dp(4))
            isSingleLine = true
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(8), 0, 0) }
            addView(pill)
        }
    }

    /**
     * The session-ended banner (v1.5.17, owner's revision):
     * a pink band with its own red frame (the card's frame
     * stays the normal hairline), a warning icon, the
     * "Sign-in needed" title and the "Session ended" tag, and
     * the hint line under it aligned exactly with the band's
     * left edge.
     */
    private fun sessionEndedBanner(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(9), 0, 0)
        }
        val band = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(palette.iconBoxRedBg)
                setStroke(dp(1), palette.bannerBorder)
            }
            setPadding(dp(11), dp(9), dp(11), dp(9))
        }
        band.addView(Ui.icon(this, R.drawable.ic_warn, palette.bannerText, 18))
        band.addView(TextView(this).apply {
            text = s.sessionDeadTitle
            textSize = ts(13.5f)
            typeface = Fonts.bold(this@MainActivity)
            setTextColor(palette.bannerText)
            setPadding(dp(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        })
        band.addView(TextView(this).apply {
            text = s.sessionDeadTag
            textSize = ts(12f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.bannerTextSoft)
        })
        wrap.addView(band)
        wrap.addView(TextView(this).apply {
            text = s.sessionDeadHint
            textSize = ts(12f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.45f)
            setPadding(0, dp(7), 0, 0)
        })
        return wrap
    }

    /** Row 1 of the detailed card: avatar + name + action icons. */
    private fun cardTitleRow(row: Row, sleeping: Boolean): View {
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (selectionMode) {
            // The selection checkbox (v1.5.17): an accent-filled
            // circle with a white check while selected, a plain
            // ring while not.
            val selected = row.slotId in selectedSlots
            val box = FrameLayout(this).apply {
                background = if (selected) {
                    Ui.circle(palette.accent)
                } else {
                    Ui.ring(palette.ringGray, 2, this@MainActivity)
                }
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                    .apply { setMargins(0, 0, dp(10), 0) }
            }
            if (selected) {
                val check = Ui.icon(this, R.drawable.ic_check, Color.WHITE, 14)
                check.layoutParams = FrameLayout.LayoutParams(
                    dp(14), dp(14), Gravity.CENTER,
                )
                box.addView(check)
            }
            titleRow.addView(box)
        }
        val avatarWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            clipChildren = false
        }
        val avatar = avatarView(row, 46)
        // Sleeping accounts are dimmed (owner spec v1.5.8): the
        // avatar drops to half strength on top of the existing
        // desaturation, and the name below uses the faint colour.
        if (sleeping) avatar.alpha = 0.5f
        avatarWrap.addView(avatar)
        when (row.status) {
            AccountStatus.ACTIVE -> {
                val dot = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Palette.GREEN)
                        setStroke(dp(2), palette.card)
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        dp(12), dp(12), Gravity.BOTTOM or Gravity.END,
                    )
                }
                avatarWrap.addView(dot)
            }
            AccountStatus.SLEEPING -> {
                // The moon badge (owner spec v1.5.8, emphasised by
                // the owner as the primary sleep marker besides the
                // dimming): a filled circle in the secondary text
                // colour with a card-coloured crescent cut into it,
                // halo-stroked in the card colour so it stays
                // clearly visible over photos and initials alike,
                // at the avatar's bottom-end corner.
                val badge = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(palette.textSecondary)
                        setStroke(dp(2), palette.card)
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        dp(16), dp(16), Gravity.BOTTOM or Gravity.END,
                    )
                }
                val moon = Ui.icon(this, R.drawable.ic_moon, palette.card, 10)
                moon.layoutParams = FrameLayout.LayoutParams(
                    dp(10), dp(10), Gravity.CENTER,
                )
                badge.addView(moon)
                avatarWrap.addView(badge)
            }
            AccountStatus.NOT_LOGGED_IN -> Unit
        }
        titleRow.addView(avatarWrap)
        // Name column (v1.5.18, the final card design): the
        // bold name on top and a sub row under it holding the
        // small plan badge and, when the account has one, its
        // label chip. Since v1.5.19 the badge is shifted left
        // by its own horizontal padding (the owner's
        // correction), so the badge TEXT starts exactly at
        // the name's left edge and the badge background
        // reaches 7dp further left. The column takes the free
        // width, so the action icons stay right-aligned; the
        // name ellipsises when it is too long. (v1.5.17's
        // fixed name slot and separate label zone are gone.)
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        nameCol.addView(TextView(this).apply {
            text = row.name
            textSize = ts(16.5f)
            typeface = Fonts.bold(this@MainActivity)
            setTextColor(if (sleeping) palette.textFaint else palette.text)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            letterSpacing = -0.01f
        })
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(4), 0, 0) }
        }
        val planName = s.displayPlanName(row.meta.planName)
        if (planName != null) {
            subRow.addView(TextView(this).apply {
                text = planName
                textSize = ts(9.5f)
                typeface = Fonts.bold(this@MainActivity)
                setTextColor(palette.iconBlue)
                background = Ui.rounded(
                    palette.iconBoxBg, 99f, this@MainActivity,
                )
                setPadding(dp(7), dp(2), dp(7), dp(2))
                isSingleLine = true
                // v1.5.22: no negative left margin any more. The
                // pill background starts flush with the name's
                // left edge (the v1.5.19 -7dp shift is revoked);
                // the text inside still starts 7dp in, from the
                // padding above.
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            })
        }
        val label = row.meta.label
        if (!label.isNullOrBlank()) {
            val color = Accents.labelColor(label)
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (planName != null) {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(dp(6), 0, 0, 0) }
                }
            }
            chip.addView(View(this).apply {
                background = Ui.circle(color)
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8))
            })
            chip.addView(TextView(this).apply {
                text = label
                textSize = ts(12f)
                typeface = Fonts.semiBold(this@MainActivity)
                setTextColor(palette.chipText)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(6), 0, 0, 0)
            })
            subRow.addView(chip)
        }
        nameCol.addView(subRow)
        titleRow.addView(nameCol)
        if (!selectionMode) {
            titleRow.addView(cardIcon(R.drawable.ic_open, palette.textSecondary) {
                openAccount(row.slotId)
            })
            titleRow.addView(cardIcon(
                R.drawable.ic_pin,
                if (row.meta.pinned) palette.accent else palette.textSecondary,
            ) {
                AccountMetaStore.update(this, row.slotId) {
                    it.copy(pinned = !it.pinned)
                }
                refreshAll()
            })
            // v1.5.36: the reset bell, between pin and overflow.
            titleRow.addView(cardIcon(
                R.drawable.ic_bell,
                if (row.meta.resetNotify) palette.accent else palette.textSecondary,
            ) {
                val want = !row.meta.resetNotify
                AccountMetaStore.update(this, row.slotId) {
                    it.copy(resetNotify = want)
                }
                toast(
                    if (want) s.resetNotifyOn(row.name)
                    else s.resetNotifyOff(row.name),
                )
                ResetNotifyScheduler.reschedule(this)
                if (want) ResetNotify.checkNow(this)
                refreshAll()
            })
            titleRow.addView(cardIcon(R.drawable.ic_more_vert, palette.textSecondary) {
                showAccountSheet(row)
            })
        }
        return titleRow
    }

    /** One small outline action icon of the card's title row. */
    private fun cardIcon(iconRes: Int, tint: Int, action: () -> Unit): View {
        val wrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            onTap { action() }
        }
        val icon = Ui.icon(this, iconRes, tint, 19)
        icon.layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER)
        wrap.addView(icon)
        return wrap
    }

    /** The single muted line that replaces rows 2 and 3 when
     *  there is nothing truthful to show there yet. */
    private fun mutedCardLine(text: String): View = TextView(this).apply {
        this.text = text
        textSize = ts(11.5f)
        typeface = Fonts.semiBold(this@MainActivity)
        setTextColor(palette.textFaint)
        setPadding(0, dp(8), 0, 0)
    }

    /**
     * Row 2 of the detailed card (final design, v1.5.18; figure
     * changed in v1.5.22): the quota bar spans the card's full
     * width, with the used percentage bold in the accent colour
     * on its right. Since v1.5.22 the bar shows the additional
     * tokens used percentage (the same figure as the "Token
     * tambahan" pill); when the account has no topup data it
     * falls back to the weekly used percentage. The bar fill is
     * the accent while there is room, amber once usage reaches
     * 80 percent, and red when the limit is full (v1.5.8).
     */
    private fun quotaBarRow(meta: AccountMeta): View {
        // v1.5.22: additional-tokens used first (100 minus the
        // remaining topup percentage), weekly used as fallback.
        val usedInt = meta.usage?.let { (100 - it).coerceIn(0, 100) }
            ?: meta.usageUsedPct?.let {
                Math.round(it).toInt().coerceIn(0, 100)
            }
        val barColor = quotaBarColor(usedInt)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, 0)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(palette.track, 99f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(0, dp(8), 1f)
        }
        val fillPct = usedInt ?: 0
        bar.addView(View(this).apply {
            background = Ui.rounded(barColor, 99f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, fillPct.toFloat(),
            )
        })
        bar.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - fillPct).toFloat(),
            )
        })
        row.addView(bar)
        row.addView(TextView(this).apply {
            // Privacy mode (v1.5.17): the bar still shows, the
            // percentage itself is masked.
            text = if (SettingsPrefs.isPrivacyMode(this@MainActivity)) {
                "••%"
            } else {
                usedInt?.let { "$it%" } ?: ""
            }
            textSize = ts(15f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.iconBlue)
            gravity = Gravity.END
            isSingleLine = true
            minWidth = dp(38)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(10), 0, 0, 0) }
        })
        return row
    }

    /** Bar colour by used percentage (v1.5.8 spec): the same
     *  thresholds now apply to the topup figure (v1.5.22). */
    private fun quotaBarColor(usedPct: Int?): Int = when {
        usedPct == null -> palette.accent
        usedPct >= 100 -> Palette.rgb(0xE5, 0x48, 0x4D)
        usedPct >= WEEKLY_AMBER_THRESHOLD -> Palette.rgb(0xE8, 0x93, 0x0C)
        else -> palette.accent
    }

    /**
     * Row 3 of the detailed card: the weekly reset line on the
     * left and the extra-tokens pill on the right. The pill is
     * the per-account quota check trigger (v1.5.8): tapping it
     * asks this account's own checker service to run the usage
     * reader off-screen, so no session screen opens; the figures
     * on the card update when the read lands. A sleeping account
     * is read the same way and stays asleep - the read never
     * touches its sleep flag.
     *
     * While this account's check is running, the pill carries
     * the checking label instead of the figures. (v1.5.15: the
     * last-checked stamp that sat under the reset line in
     * v1.5.14 is removed on the owner's order; the left column
     * now holds the reset line alone.)
     */
    private fun resetRow(row: Row): View {
        val meta = row.meta
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, 0)
        }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        // v1.5.29: the reset line comes from the shared builder,
        // so it renders exactly like the onboarding sample card's.
        leftCol.addView(PageUi.resetLineView(this, palette, scale, s, meta.weeklyReset).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        })
        line.addView(leftCol)
        val checking = quotaCheckingSince.containsKey(row.slotId)
        val extraUsed = meta.usage?.let { (100 - it).coerceIn(0, 100) }
        val pill = TextView(this).apply {
            text = when {
                checking -> s.checkingLabel
                // Privacy mode (v1.5.17): the remaining-token
                // figure is masked; the pill (and its tap-to-
                // check behaviour) stays.
                SettingsPrefs.isPrivacyMode(this@MainActivity) ->
                    s.extraTokensPill(null, "•••")
                else -> s.extraTokensPill(extraUsed, meta.tokensLeft)
            }
            textSize = ts(12f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.iconBlue)
            background = Ui.rounded(palette.iconBoxBg, 99f, this@MainActivity)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            isSingleLine = true
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                // v1.5.32: the extra-tokens pill is a fixed width
                // (see extraTokensPillWidth); only the Checking
                // pill keeps wrap content.
                if (checking) ViewGroup.LayoutParams.WRAP_CONTENT
                else extraTokensPillWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(8), 0, 0, 0) }
            onTap { startQuotaCheckFromCard(row) }
        }
        line.addView(pill)
        return line
    }

    /**
     * Starts the off-screen quota check for one account from its
     * card pill (v1.5.8). The account's own checker service (the
     * process that owns the account's WebView profile) runs the
     * same [UsageReader] the session screen uses, on an
     * off-screen WebView; the result toast comes from that
     * service, in the same wording as the in-session check. The
     * dashboard only announces that the check started.
     *
     * v1.5.14: the tap is routed through the dashboard queue.
     * While a queue run is under way the tapped account does
     * not start a parallel check - it moves to the front of the
     * waiting list instead; a tap for the account already being
     * checked only repeats the announcement. With no queue
     * running, the tap starts this account's check on its own,
     * tracked the same way so the card shows it running.
     */
    /** v1.5.22: after returning from a session, check just
     *  that account with the same service the card pill starts,
     *  so a login done inside the session shows up on the card
     *  without tapping anything. Silent: no toast, the card
     *  pill shows the checking state. If a queue run is already
     *  under way the slot jumps to the front of it instead. */
    private fun autoCheckReturnedSession() {
        val slotId = openedSessionSlot ?: return
        openedSessionSlot = null
        if (lockEngaged) return
        if (quotaCheckingSince.containsKey(slotId)) return
        if (quotaQueue.isActive) {
            quotaQueue.prioritize(slotId)
            return
        }
        if (startQuotaService(slotId)) beginTrackedCheck(slotId)
    }

    private fun startQuotaCheckFromCard(row: Row) {
        val slotId = row.slotId
        when {
            quotaCheckingSince.containsKey(slotId) -> {
                toast(s.checkQuotaChecking)
            }
            quotaQueue.isActive -> {
                quotaQueue.prioritize(slotId)
                toast(s.checkQuotaChecking)
            }
            startQuotaService(slotId) -> {
                beginTrackedCheck(slotId)
                toast(s.checkQuotaChecking)
            }
            else -> {
                toast(s.diagFailureLabel(null))
            }
        }
    }

    /** Starts one account's checker service in quota mode. */
    private fun startQuotaService(slotId: String): Boolean =
        RefreshCoordinator.requestRefresh(
            this, RefreshLogic.Trigger.MANUAL,
            targetSlots = listOf(slotId),
        )

    /** Marks a dashboard-started check as in flight and makes
     *  sure the completion poll is running. */
    private fun beginTrackedCheck(slotId: String) {
        quotaCheckingSince[slotId] = System.currentTimeMillis()
        quotaHandler.removeCallbacks(quotaPollRunnable)
        quotaHandler.postDelayed(quotaPollRunnable, QUOTA_POLL_MS)
        refreshCards()
    }

    /**
     * Plans and starts a full dashboard queue run (v1.5.14):
     * every account that holds a session on this phone, in card
     * order (pinned first), checked strictly one at a time.
     * Called when the app opens and on pull-to-refresh; a run
     * already under way keeps its running slot and only gets a
     * fresh waiting list.
     */
    private fun startQuotaQueue() {
        val plan = QuotaQueuePlanner.plan(rows().map { it.slotId }) { slotId ->
            File(dataDir, "app_webview_$slotId").exists()
        }
        quotaQueue.enqueuePlan(plan)
        advanceQuotaQueue()
        if (!quotaQueue.isActive && quotaCheckingSince.isEmpty()) {
            swipeRefresh?.isRefreshing = false
        }
    }

    /**
     * The opening-the-app trigger for [startQuotaQueue]
     * (v1.5.14), with its guards: never under the app lock,
     * never while a run is already going, never with no
     * accounts, and not again within the cooldown after the
     * last automatic run, so quick re-entries do not re-check
     * the whole list back to back. Pull-to-refresh is the
     * manual path and skips the cooldown on purpose.
     */
    private fun maybeStartAutoQuotaQueue() {
        if (lockEngaged) return
        if (quotaQueue.isActive || quotaCheckingSince.isNotEmpty()) return
        if (AccountStore.load(this).isEmpty()) return
        val prefs = getSharedPreferences(PREFS_QUOTA_AUTO, MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_AUTO_RUN, 0L) < AUTO_QUEUE_COOLDOWN_MS) {
            return
        }
        prefs.edit().putLong(KEY_LAST_AUTO_RUN, now).apply()
        startQuotaQueue()
    }

    /**
     * Starts the queue's next waiting check when no tracked
     * check is running, so two account processes never boot at
     * once for the dashboard. A slot whose service cannot even
     * start counts as done and the line moves on. When nothing
     * is left anywhere, the pull-to-refresh spinner stops.
     */
    private fun advanceQuotaQueue() {
        while (quotaCheckingSince.isEmpty()) {
            val next = quotaQueue.startNext() ?: break
            if (startQuotaService(next)) {
                beginTrackedCheck(next)
            } else {
                quotaQueue.completeCurrent()
            }
        }
        if (!quotaQueue.isActive && quotaCheckingSince.isEmpty()) {
            swipeRefresh?.isRefreshing = false
        }
    }

    /**
     * Watches the in-flight dashboard checks for their finish
     * (v1.5.14). A check is done when its account's diagnostic
     * record or its last-checked stamp is newer than the start
     * (the reader writes both through the on-disk stores every
     * process reads), or when the tracking timeout passes - the
     * checker service's own watchdog has ended the run by then
     * either way. Finishing the queue's running slot advances
     * the queue; the cards refresh so the new figures, the
     * last-checked stamp and any session-ended marker land.
     */
    private fun pollQuotaChecks() {
        if (quotaCheckingSince.isEmpty()) return
        val now = System.currentTimeMillis()
        val finishedSlots = quotaCheckingSince.entries
            .filter { (slotId, since) ->
                now - since > QUOTA_TRACK_TIMEOUT_MS ||
                    (UsageDiagStore.last(this, slotId)?.timeMs ?: 0L) > since ||
                    AccountMetaStore.get(this, slotId).lastCheckAt > since
            }
            .map { it.key }
        if (finishedSlots.isEmpty()) return
        finishedSlots.forEach { slotId ->
            quotaCheckingSince.remove(slotId)
            if (quotaQueue.current == slotId) quotaQueue.completeCurrent()
        }
        refreshCards()
        advanceQuotaQueue()
    }

    // --------------------------------------------------------------- sheets

    /** Bottom sheet shell shared by the account menu and switcher. */
    private fun bottomSheet(content: LinearLayout): Dialog {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(26).toFloat(), dp(26).toFloat(),
                    dp(26).toFloat(), dp(26).toFloat(),
                    0f, 0f, 0f, 0f,
                )
                setColor(palette.card)
            }
            setPadding(dp(20), dp(14), dp(20), dp(30))
        }
        val grab = View(this).apply {
            background = Ui.rounded(palette.grab, 99f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(5))
                .apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setMargins(0, 0, 0, dp(16))
                }
        }
        sheet.addView(grab)
        sheet.addView(content)
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setGravity(Gravity.BOTTOM)
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        return dialog
    }

    private fun sheetItem(iconRes: Int, iconColor: Int, label: String, labelColor: Int, action: () -> Unit): View {
        val iconView = Ui.icon(this, iconRes, iconColor, 19)
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(13), dp(10), dp(13))
            onTap { action() }
        }
        val iconWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        val lp = iconView.layoutParams
        iconView.layoutParams = FrameLayout.LayoutParams(
            lp?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            lp?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
        iconWrap.addView(iconView)
        item.addView(iconWrap)
        item.addView(TextView(this).apply {
            text = label
            textSize = ts(15f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(labelColor)
            setPadding(dp(13), 0, 0, 0)
        })
        return item
    }

    private fun showAccountSheet(row: Row) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        header.addView(avatarView(row, 40))
        val headerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, 0, 0)
        }
        headerTexts.addView(TextView(this).apply {
            text = row.name
            textSize = ts(15.5f)
            typeface = Fonts.semiBold(this@MainActivity)
            setTextColor(palette.text)
        })
        headerTexts.addView(TextView(this).apply {
            val slotNumber = row.slotId.filter { it.isDigit() }.trimStart('0')
            val statusLabel = when (row.status) {
                AccountStatus.ACTIVE -> s.active
                AccountStatus.SLEEPING -> s.asleep
                AccountStatus.NOT_LOGGED_IN -> s.notSignedIn
            }
            text = "Slot ${slotNumber.padStart(2, '0')} · $statusLabel"
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(1), 0, 0)
        })
        header.addView(headerTexts)
        content.addView(header)
        content.addView(View(this).apply {
            setBackgroundColor(palette.border)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
            ).apply { setMargins(0, 0, 0, dp(8)) }
        })

        lateinit var dialog: Dialog
        val sleeping = row.status == AccountStatus.SLEEPING
        // The card menu (v1.5.8): rename, photo, sleep/wake,
        // delete. Pinning is not here any more - it has its own
        // toggle icon on the card's title row.
        content.addView(sheetItem(
            R.drawable.ic_pencil, palette.text, s.rename, palette.text,
        ) {
            dialog.dismiss()
            showRenameDialog(row.slotId, row.name)
        })
        content.addView(sheetItem(
            R.drawable.ic_image, palette.text, s.changePhoto, palette.text,
        ) {
            dialog.dismiss()
            pendingPhotoSlot = row.slotId
            pickPhotoLauncher.launch("image/*")
        })
        content.addView(sheetItem(
            R.drawable.ic_tag, palette.text, s.labelMenuLabel, palette.text,
        ) {
            dialog.dismiss()
            showLabelDialog(row)
        })
        // Per-account lock toggle (v1.5.17): a sheet row with
        // the pill switch, same shape as the other items.
        val lockToggle = PillSwitch(this).apply {
            setChecked(row.meta.lockAccount, animate = false)
            onToggle = { want ->
                if (want) {
                    val keyguard = getSystemService(KeyguardManager::class.java)
                    if (keyguard == null || !keyguard.isDeviceSecure) {
                        // No screen lock to gate with: say so and
                        // keep the account lock off.
                        setChecked(false)
                        toast(s.toastSetDeviceLock)
                    } else {
                        AccountMetaStore.update(
                            this@MainActivity, row.slotId,
                        ) { it.copy(lockAccount = true) }
                        setChecked(true)
                    }
                } else {
                    AccountMetaStore.update(
                        this@MainActivity, row.slotId,
                    ) { it.copy(lockAccount = false) }
                    setChecked(false)
                }
            }
        }
        val lockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
        }
        val lockIconWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        val lockIcon = Ui.icon(this, R.drawable.ic_lock, palette.text, 19)
        lockIcon.layoutParams = FrameLayout.LayoutParams(
            dp(19), dp(19), Gravity.CENTER,
        )
        lockIconWrap.addView(lockIcon)
        lockRow.addView(lockIconWrap)
        lockRow.addView(TextView(this).apply {
            text = s.lockAccountLabel
            textSize = ts(15f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.text)
            setPadding(dp(13), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        })
        lockRow.addView(lockToggle)
        content.addView(lockRow)
        content.addView(sheetItem(
            R.drawable.ic_moon, palette.text,
            if (sleeping) s.wakeUp else s.putToSleep,
            palette.text,
        ) {
            dialog.dismiss()
            setSleeping(row.slotId, !sleeping)
        })
        content.addView(sheetItem(
            // v1.5.22: the thin check again, like every other
            // menu row. This is an action icon, not a selection
            // mark, so the filled circle does not belong here.
            R.drawable.ic_check, palette.text,
            s.selectLabel, palette.text,
        ) {
            dialog.dismiss()
            enterSelectionMode(row.slotId)
        })
        content.addView(sheetItem(
            R.drawable.ic_trash, Palette.RED, s.deleteAccount, Palette.RED,
        ) {
            dialog.dismiss()
            showDeleteDialog(row.slotId, row.name)
        })
        dialog = bottomSheet(content)
        dialog.show()
    }

    /**
     * Puts an account to sleep or wakes it (v1.5.8). Sleeping is
     * the meta flag the status, the card dimming and the moon
     * badge already key off; two things follow from it here:
     * the account's session activity finishes itself the next
     * time it comes to the front (see MuseSessionActivity's
     * resume check, which is what "close the session" means
     * across processes), and the background sidebar check skips
     * the account while it sleeps (see UnreadCheckService).
     * Waking just clears the flag; opening the session wakes
     * the account too, as before.
     */
    private fun setSleeping(slotId: String, sleep: Boolean) {
        AccountMetaStore.update(this, slotId) { it.copy(sleeping = sleep) }
        refreshAll()
    }

    private fun showSwitcherSheet(currentSlotId: String) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(TextView(this).apply {
            text = s.switchAccount
            textSize = ts(17f)
            typeface = Fonts.bold(this@MainActivity)
            setTextColor(palette.text)
            setPadding(0, 0, 0, dp(6))
        })
        lateinit var dialog: Dialog
        rows().forEach { row ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(10), dp(2), dp(10))
                onTap {
                    dialog.dismiss()
                    if (row.slotId != currentSlotId) openAccount(row.slotId)
                }
            }
            item.addView(avatarView(row, 40))
            item.addView(TextView(this).apply {
                text = row.name
                textSize = ts(16f)
                typeface = Fonts.regular(this@MainActivity)
                setTextColor(palette.text)
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (row.slotId == currentSlotId) {
                item.addView(TextView(this).apply {
                    text = s.active
                    textSize = ts(12.5f)
                    typeface = Fonts.bold(this@MainActivity)
                    setTextColor(palette.accent)
                })
            }
            content.addView(item)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll)
        }
        dialog = bottomSheet(wrap)
        dialog.show()
    }

    // ------------------------------------------------------------- actions

    private fun openAccount(slotId: String) {
        // Per-account lock (v1.5.17): a locked account shows
        // its lock screen first and opens only after the
        // device credential check passes (once per slot per
        // app session). Everything else about opening is the
        // unchanged path in doOpenAccount.
        val meta = AccountMetaStore.get(this, slotId)
        if (meta.lockAccount && slotId !in unlockedSlots) {
            showAccountLockGate(slotId)
            return
        }
        doOpenAccount(slotId)
    }

    private fun doOpenAccount(slotId: String) {
        // Tapping a sleeping account wakes it and opens it.
        if (AccountMetaStore.get(this, slotId).sleeping) {
            AccountMetaStore.update(this, slotId) { it.copy(sleeping = false) }
        }
        AccountMetaStore.setLastOpened(this, slotId)
        val slot = AccountRegistry.slotById(slotId) ?: return
        val intent = Intent(this, slot.activity).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, slotId)
            // Fresh display name for the session chip (v1.5.33):
            // the session process may hold a stale
            // SharedPreferences cache for this slot.
            putExtra(MuseSessionActivity.EXTRA_NAME, AccountStore.nameOf(this@MainActivity, slotId))
        }
        // v1.5.22: remember which session was opened, so
        // onResume can auto-check just this account on return.
        openedSessionSlot = slotId
        startActivity(intent)
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
    }

    /**
     * The per-account lock screen (v1.5.17): the account's
     * avatar and name, the ACCOUNT LOCKED chip, the short
     * explanation, and the Unlock button that runs the same
     * KeyguardManager credential prompt as the app lock. A
     * phone without a screen lock gets the set-one-first toast
     * instead (the gate cannot be honoured without one).
     */
    private fun buildAccountLockOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(palette.bg)
            setPadding(dp(40), dp(24), dp(40), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isClickable = true
        }
        accountLockAvatar = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
        }
        overlay.addView(accountLockAvatar)
        accountLockName = TextView(this).apply {
            textSize = ts(19f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        overlay.addView(accountLockName)
        overlay.addView(TextView(this).apply {
            text = s.accountLockedChip
            textSize = ts(11.5f)
            typeface = Fonts.extraBold(this@MainActivity)
            setTextColor(palette.lockChipText)
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.lockChipBg, 99f, this@MainActivity)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            letterSpacing = 0.05f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(12), 0, 0) }
        })
        overlay.addView(TextView(this).apply {
            text = s.accountLockText
            textSize = ts(13.5f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            setPadding(0, dp(12), 0, 0)
        })
        val unlock = TextView(this).apply {
            text = s.unlockAccountLabel
            textSize = ts(14.5f)
            typeface = Fonts.extraBold(this@MainActivity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.rounded(palette.accent, 99f, this@MainActivity)
            setPadding(dp(34), dp(13), dp(34), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(22), 0, 0) }
            onTap { launchAccountUnlock() }
        }
        overlay.addView(unlock)
        val cancel = TextView(this).apply {
            text = s.cancel
            textSize = ts(14f)
            typeface = Fonts.semiBold(this@MainActivity)
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondary)
            setPadding(dp(20), dp(14), dp(20), dp(6))
            onTap {
                pendingLockSlot = null
                accountLockOverlay.visibility = View.GONE
                updateLockStatusBar()
            }
        }
        overlay.addView(cancel)
        Ui.applySystemBarInsets(overlay)
        return overlay
    }

    private fun showAccountLockGate(slotId: String) {
        val row = rows().firstOrNull { it.slotId == slotId } ?: return
        pendingLockSlot = slotId
        accountLockAvatar.removeAllViews()
        accountLockAvatar.addView(avatarView(row, 76))
        accountLockName.text = row.name
        accountLockOverlay.visibility = View.VISIBLE
        updateLockStatusBar()
        accountLockOverlay.post { launchAccountUnlock() }
    }

    private fun launchAccountUnlock() {
        val slot = pendingLockSlot ?: return
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            pendingLockSlot = null
            accountLockOverlay.visibility = View.GONE
            updateLockStatusBar()
            toast(s.toastSetDeviceLock)
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            s.unlockAccountLabel,
            s.accountLockText,
        )
        if (intent == null) {
            // No lock UI available; do not strand the user.
            pendingLockSlot = null
            accountLockOverlay.visibility = View.GONE
            updateLockStatusBar()
            unlockedSlots.add(slot)
            doOpenAccount(slot)
            return
        }
        try {
            accountUnlockLauncher.launch(intent)
        } catch (_: Exception) {
            pendingLockSlot = null
            accountLockOverlay.visibility = View.GONE
            updateLockStatusBar()
        }
    }

    // ------------------------------------------------------ labels (v1.5.17)

    /**
     * The Label dialog from the account sheet: every known
     * label as a tappable dot-and-name row (the account's own
     * label marked), a "new label" row that asks for the name,
     * and, when the account wears one, a remove row. Picking
     * writes the meta and registers the label.
     */
    private fun showLabelDialog(row: Row) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        lateinit var handle: ThemedDialogs.Handle
        fun currentLabel(): String? =
            AccountMetaStore.get(this, row.slotId).label
        fun setLabel(value: String?) {
            AccountMetaStore.update(this, row.slotId) {
                it.copy(label = value)
            }
            if (value != null) LabelStore.register(this, value)
            handle.dismiss()
            refreshAll()
        }
        fun rebuild() {
            column.removeAllViews()
            LabelStore.all(this).forEach { label ->
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    if (label == currentLabel()) {
                        background = Ui.rounded(
                            palette.iconBoxBg, 12f, this@MainActivity,
                        )
                    }
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(0, 0, 0, dp(6)) }
                    onTap { setLabel(label) }
                    setOnLongClickListener { view ->
                        val menu = PopupMenu(this@MainActivity, view)
                        menu.menu.add(0, 1, 0, s.labelRenameLabel)
                        menu.menu.add(0, 2, 0, s.labelDeleteLabel)
                        menu.setOnMenuItemClickListener { picked ->
                            when (picked.itemId) {
                                1 -> showRenameLabelDialog(label) {
                                    rebuild()
                                    refreshAll()
                                }
                                2 -> showDeleteLabelDialog(label) {
                                    rebuild()
                                    refreshAll()
                                }
                            }
                            true
                        }
                        menu.show()
                        true
                    }
                }
                item.addView(View(this).apply {
                    background = Ui.circle(Accents.labelColor(label))
                    layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
                })
                item.addView(TextView(this).apply {
                    text = label
                    textSize = ts(15f)
                    typeface = Fonts.semiBold(this@MainActivity)
                    setTextColor(palette.text)
                    setPadding(dp(11), 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                    )
                })
                if (label == currentLabel()) {
                    item.addView(Ui.checkCircle(this, palette, 20))
                }
                column.addView(item)
            }
            val newRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, dp(6)) }
                onTap {
                    handle.dismiss()
                    val input = ThemedDialogs.input(
                        this@MainActivity, palette, scale, s.labelNameHint,
                    )
                    ThemedDialogs.show(
                        activity = this@MainActivity,
                        palette = palette,
                        scale = scale,
                        title = s.labelDialogTitle,
                        content = input,
                        primaryLabel = s.saveLabel,
                        secondaryLabel = s.cancel,
                        onPrimary = {
                            val value = LabelStore.clean(input.text.toString())
                            if (value.isNotEmpty()) {
                                AccountMetaStore.update(
                                    this@MainActivity, row.slotId,
                                ) { it.copy(label = value) }
                                LabelStore.register(this@MainActivity, value)
                                refreshAll()
                            }
                        },
                    )
                }
            }
            newRow.addView(Ui.icon(this, R.drawable.ic_plus, palette.iconBlue, 18))
            newRow.addView(TextView(this).apply {
                text = s.labelNewLabel
                textSize = ts(15f)
                typeface = Fonts.semiBold(this@MainActivity)
                setTextColor(palette.iconBlue)
                setPadding(dp(11), 0, 0, 0)
            })
            column.addView(newRow)
            if (!currentLabel().isNullOrBlank()) {
                val removeRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    onTap { setLabel(null) }
                }
                removeRow.addView(
                    Ui.icon(this, R.drawable.ic_close, Palette.RED, 18),
                )
                removeRow.addView(TextView(this).apply {
                    text = s.labelRemoveLabel
                    textSize = ts(15f)
                    typeface = Fonts.semiBold(this@MainActivity)
                    setTextColor(Palette.RED)
                    setPadding(dp(11), 0, 0, 0)
                })
                column.addView(removeRow)
            }
        }
        rebuild()
        handle = ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.labelDialogTitle,
            content = column,
            primaryLabel = s.closeLabel,
            onPrimary = {},
        )
    }

    /** Renames a label (v1.5.21): the input opens with the old
     *  name filled in. A name already used by another label is
     *  refused with a toast and the dialog opens again with the
     *  attempted name, so it can be fixed. */
    private fun showRenameLabelDialog(
        oldLabel: String,
        initial: String = oldLabel,
        onDone: () -> Unit,
    ) {
        val input = ThemedDialogs.input(
            this, palette, scale, s.labelNameHint, initial,
        )
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.labelRenameLabel,
            content = input,
            primaryLabel = s.saveLabel,
            secondaryLabel = s.cancel,
            onPrimary = {
                val value = LabelStore.clean(input.text.toString())
                if (value.isEmpty() || value == oldLabel) return@show
                val clash = LabelStore.all(this).any {
                    it.equals(value, ignoreCase = true) &&
                        !it.equals(oldLabel, ignoreCase = true)
                }
                if (clash) {
                    toast(s.labelNameTaken)
                    showRenameLabelDialog(oldLabel, value, onDone)
                    return@show
                }
                LabelStore.rename(this, oldLabel, value)
                if (labelFilter == oldLabel) labelFilter = value
                onDone()
            },
        )
    }

    /** Deletes a label entirely (v1.5.21): the label leaves
     *  the registry and every account wearing it loses it. */
    private fun showDeleteLabelDialog(label: String, onDone: () -> Unit) {
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.labelDeleteLabel,
            message = s.labelDeleteConfirm.replace("{label}", label),
            messageCentered = false,
            primaryLabel = s.deleteLabel,
            secondaryLabel = s.cancel,
            danger = true,
            onPrimary = {
                LabelStore.remove(this, label)
                if (labelFilter == label) labelFilter = null
                onDone()
            },
        )
    }

    // ------------------------------------------- bulk selection (v1.5.17)

    /** The bottom action bar of selection mode: Pin (the same
     *  upright pin icon the cards use), Sleep, Delete, Cancel. */
    private fun buildSelectionBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.cardDrawable(this@MainActivity, 0f)
            setPadding(dp(12), dp(10), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            visibility = View.GONE
        }
        fun item(
            iconRes: Int,
            iconColor: Int,
            label: String,
            labelColor: Int,
            action: () -> Unit,
        ): LinearLayout {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                onTap { action() }
            }
            cell.addView(Ui.icon(this, iconRes, iconColor, 21))
            cell.addView(TextView(this).apply {
                text = label
                textSize = ts(12f)
                typeface = Fonts.semiBold(this@MainActivity)
                setTextColor(labelColor)
                gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, 0)
            })
            return cell
        }
        bar.addView(item(
            R.drawable.ic_pin, palette.text, s.bulkPinLabel, palette.text,
        ) { bulkPin() })
        bar.addView(item(
            R.drawable.ic_moon, palette.text, s.bulkSleepLabel, palette.text,
        ) { bulkSleep() })
        bar.addView(item(
            R.drawable.ic_trash, Palette.RED, s.deleteLabel, Palette.RED,
        ) { bulkDelete() })
        bar.addView(item(
            R.drawable.ic_close, palette.text, s.cancel, palette.text,
        ) { exitSelectionMode() })
        return bar
    }

    private fun enterSelectionMode(initialSlot: String) {
        selectionMode = true
        selectedSlots.clear()
        selectedSlots.add(initialSlot)
        updateSelectionChrome()
        refreshCards()
    }

    private fun exitSelectionMode() {
        selectionMode = false
        selectedSlots.clear()
        updateSelectionChrome()
        refreshCards()
    }

    private fun toggleSelected(slotId: String) {
        if (!selectedSlots.add(slotId)) selectedSlots.remove(slotId)
        updateSelectionChrome()
        refreshCards()
    }

    /** Header and bar follow the selection state: the title
     *  becomes the count, Select all appears, the subtitle
     *  hides, and the action bar shows. */
    private fun updateSelectionChrome() {
        if (!::selectionBar.isInitialized) return
        if (selectionMode) {
            dashboardTitle.text = s.selectedCount(selectedSlots.size)
            dashboardSubtitle.visibility = View.GONE
            selectAllButton.visibility = View.VISIBLE
            selectionBar.visibility = View.VISIBLE
        } else {
            dashboardTitle.text = s.dashboardTitle
            dashboardSubtitle.visibility = View.VISIBLE
            selectAllButton.visibility = View.GONE
            selectionBar.visibility = View.GONE
        }
    }

    private fun bulkPin() {
        selectedSlots.forEach { slotId ->
            AccountMetaStore.update(this, slotId) { it.copy(pinned = true) }
        }
        exitSelectionMode()
        refreshAll()
    }

    private fun bulkSleep() {
        selectedSlots.forEach { slotId ->
            AccountMetaStore.update(this, slotId) { it.copy(sleeping = true) }
        }
        exitSelectionMode()
        refreshAll()
    }

    /** Bulk delete always confirms first (owner's rule). */
    private fun bulkDelete() {
        val targets = selectedSlots.toList()
        if (targets.isEmpty()) return
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.bulkDeleteTitle(targets.size),
            message = s.bulkDeleteMessage,
            primaryLabel = s.deleteLabel,
            secondaryLabel = s.cancel,
            danger = true,
            onPrimary = {
                targets.forEach { slotId ->
                    AccountStore.remove(this, slotId)
                    AccountMetaStore.remove(this, slotId)
                    UnreadStore.clear(this, slotId)
                    UnreadScheduler.cancelSlot(this, slotId)
                }
                exitSelectionMode()
                refreshAll()
                toast(s.toastBulkDeleted(targets.size))
            },
        )
    }

    private fun showAddDialog() {
        pendingAddBitmap = null
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        // 64dp photo circle in the soft blue tint, plus icon in the
        // middle until a photo is picked (approved mockup size).
        val photoWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.iconBoxBg)
            }
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
            onTap { pickPhotoLauncher.launch("image/*") }
        }
        val plus = Ui.icon(this, R.drawable.ic_plus, palette.iconBlue, 26)
        plus.layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        photoWrap.addView(plus)
        addPhotoPlus = plus
        val preview = ImageView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        photoWrap.addView(preview)
        addPhotoPreview = preview
        container.addView(photoWrap)
        container.addView(TextView(this).apply {
            text = s.photoPickHint
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@MainActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        })
        val input = ThemedDialogs.input(
            this, palette, scale, s.nameHintExample,
        )
        container.addView(input)
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.addDialogTitle,
            content = container,
            primaryLabel = s.addLabel,
            secondaryLabel = s.cancel,
            onPrimary = {
                val slotId = AccountStore.add(this, input.text.toString())
                if (slotId == null) {
                    toast(s.toastSlotsFull)
                } else {
                    pendingAddBitmap?.let { AccountPhotos.save(this, slotId, it) }
                    pendingAddBitmap = null
                    UnreadScheduler.scheduleAll(this)
                    refreshAll()
                    openAccount(slotId)
                }
            },
            onSecondary = { pendingAddBitmap = null },
        )
    }

    private fun showRenameDialog(slotId: String, currentName: String) {
        val input = ThemedDialogs.input(
            this, palette, scale, s.nameHint, initial = currentName,
        )
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.renameDialogTitle,
            content = input,
            primaryLabel = s.saveLabel,
            secondaryLabel = s.cancel,
            onPrimary = {
                AccountStore.rename(this, slotId, input.text.toString())
                refreshAll()
            },
        )
    }

    private fun showDeleteDialog(slotId: String, name: String) {
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.deleteDialogTitle(name),
            message = s.deleteDialogMessage,
            primaryLabel = s.deleteLabel,
            secondaryLabel = s.cancel,
            danger = true,
            onPrimary = {
                AccountStore.remove(this, slotId)
                AccountMetaStore.remove(this, slotId)
                UnreadStore.clear(this, slotId)
                UnreadScheduler.cancelSlot(this, slotId)
                refreshAll()
                toast(s.toastAccountDeleted)
            },
        )
    }

    // -------------------------------------------------------------- helpers

    /** Decodes a picked image downsampled to at most ~512px. */
    private fun loadPickedBitmap(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)
    private fun ts(base: Float): Float = base * scale

    companion object {
        private const val FILTER_ALL = "semua"
        private const val FILTER_FAVORITE = "favorit"
        private const val FILTER_SLEEPING = "tidur"
        private const val LOW_USAGE_THRESHOLD = 20

        /** Weekly used-% at which the card's weekly bar turns
         *  amber (v1.5.8); at 100 it turns red. */
        private const val WEEKLY_AMBER_THRESHOLD = 80

        /** Dashboard quota queue (v1.5.14): how often the
         *  dashboard looks for a running check's finish, and how
         *  long one check may run before the dashboard stops
         *  waiting on it (just past the checker service's own
         *  270-second watchdog). */
        private const val QUOTA_POLL_MS = 2_000L
        private const val QUOTA_TRACK_TIMEOUT_MS = 285_000L

        /** Automatic queue runs (app open) cool down for ten
         *  minutes between runs; pull-to-refresh ignores this. */
        private const val AUTO_QUEUE_COOLDOWN_MS = 600_000L
        private const val PREFS_QUOTA_AUTO = "muse_quota_auto"
        private const val KEY_LAST_AUTO_RUN = "last_auto_run_ms"

        /** App-lock is asked once per process, not on every resume. */
        private var appUnlocked = false
    }
}
