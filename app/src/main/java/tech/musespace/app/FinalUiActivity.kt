package tech.musespace.app

import android.Manifest
import android.app.Dialog
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * MuseSpace 1.6.0 final UI (build 54): old-app backend,
 * approved design. Text sizes are exactly 24/16/12sp, icons
 * 24dp (chevron 20dp), profile photos 48dp everywhere.
 */
class FinalUiActivity : AppCompatActivity() {
    // Accent follows the stored user choice everywhere: app,
    // dropdown, popup and panel. Default is design blue #008BF5.
    // No opening screen: the app goes straight to the shell;
    // the system splash is a plain background without a logo.
    private val blue: Int get() {
        val key = SettingsPrefs.accent(this)
        return if (key == SettingsPrefs.ACCENT_BLUE) Color.rgb(0, 139, 245)
        else if (key == SettingsPrefs.ACCENT_CUSTOM)
            SettingsPrefs.customAccentColor(this)
        else Accents.byKey(key).color
    }
    private val blueDark: Int get() = shade(blue, 0.82f)
    private val darkMode: Boolean get() = when (SettingsPrefs.theme(this)) {
        SettingsPrefs.THEME_DARK -> true
        SettingsPrefs.THEME_LIGHT -> false
        else -> (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    private fun shade(c: Int, f: Float) = Color.rgb(
        (Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(),
        (Color.blue(c) * f).toInt())
    /** Accent tint: f=0 accent, f=1 white (light) or near-black (dark). */
    private fun tint(f: Float): Int {
        val a = blue
        val tr = if (darkMode) 10 else 255
        val tg = if (darkMode) 18 else 255
        val tb = if (darkMode) 28 else 255
        fun mix(v: Int, t: Int) = (v + (t - v) * f).toInt()
        return Color.rgb(mix(Color.red(a), tr), mix(Color.green(a), tg),
            mix(Color.blue(a), tb))
    }
    private val navy: Int get() = if (darkMode) Color.rgb(238, 246, 255)
        else Color.rgb(8, 11, 32)
    private val muted: Int get() = if (darkMode) Color.rgb(168, 188, 208)
        else Color.rgb(83, 101, 121)
    private val line: Int get() = tint(0.55f)
    private val green = Color.rgb(34, 168, 84)
    private val red = Color.rgb(222, 45, 58)
    private val greyPill = Color.rgb(120, 134, 150)
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private var shellScroll: ScrollView? = null
    private var lastPageKey = ""
    /** Last navigation-bar inset seen by the shell, reused as
     *  the single bottom padding of dialogs and sheets so
     *  they clear the bar without a second inset pass. */
    private var navBarBottomPx = 0
    /** Set when the device credential just unlocked the app,
     *  so the resume that follows does not auto-lock again. */
    private var credentialJustUnlocked = false
    private var bellDot: View? = null
    private var tab = "Dashboard"
    private val stack = ArrayDeque<Pair<String, String>>()
    private var query = ""
    private var statusFilter = "Semua"
    private var labelFilter = "Semua label"
    private var sortMode = "Nama"
    private var backupPassword = ""
    private var backupUsePassword = true
    private var backupIncludeSessions = false
    private var lastBackupResult = ""
    /** Delete-all outcome, memory only: writing it back to
     *  prefs after the wipe would leave local data behind. */
    private var lastDeleteResult = ""
    private var unlocked = false
    private var pendingPhotoSlot = ""
    private var pendingImportText: String? = null
    private var multiSelect = false
    private val selectedSlots = mutableSetOf<String>()
    private val collapsedGroups = mutableSetOf<String>()
    private var pinnedCollapsed = false
    private var backupQuery = ""
    private var backupSort = "Terbaru"
    private var agentQuery = ""
    private val faqOpen = mutableSetOf<Int>()
    private var pausedAt = 0L
    /** First open of this process instance: one full refresh
     *  through the core queue, deferred until PIN unlock. */
    private var firstOpenRefreshPending = false
    private var accountsListBox: LinearLayout? = null
    private var agentsListBox: LinearLayout? = null
    private var backupListBox: LinearLayout? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    /** Persistent coordinator snapshot: previous figures stay
     *  on screen during daily/login/add/import/manual reads,
     *  then the whole result lands in one render. */
    private var coordinatorSnapshot: RefreshCoordinator.Snapshot? = null
    private var coordinatorSnapshotKey = ""
    private var loadingLabel: TextView? = null
    private val coordinatorHandler =
        android.os.Handler(android.os.Looper.getMainLooper())
    private val coordinatorPollRunnable = object : Runnable {
        override fun run() {
            // Build 89: poll doubles as queue watchdog
            // (single-flight, background): stale running jobs
            // are finalised and due pending jobs dispatched
            // without waiting for the inexact alarm.
            RefreshCoordinator.watchdog(this@FinalUiActivity)
            val snap = RefreshCoordinator.snapshot(this@FinalUiActivity)
            val key = snap?.let {
                "${it.runId}:${it.done}/${it.total}:" +
                    "${it.terminal}:${it.pendingRetries}"
            } ?: ""
            if (key != coordinatorSnapshotKey) {
                coordinatorSnapshot = snap
                coordinatorSnapshotKey = key
                // Build 91 realtime: tiap akun selesai attempt
                // (done berubah) Dashboard/Akun render ulang
                // dari meta terbaru, bukan cuma label yang
                // bergerak. Halaman lain tidak diganggu.
                val page = stack.lastOrNull()?.first ?: tab
                if (unlocked &&
                    (page == "Dashboard" || page == "Akun")) {
                    render()
                } else if (snap != null) {
                    loadingLabel?.text = UiText.tr(
                        this@FinalUiActivity,
                        "Memperbarui ${snap.done}/${snap.total} akun",
                    )
                }
            }
            coordinatorHandler.postDelayed(this, 1_000L)
        }
    }
    private var labelTempSlot = ""
    private var labelTempValue = ""

    private val photoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && pendingPhotoSlot.isNotBlank()) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val bmp = BitmapFactory.decodeStream(input)
                    if (bmp != null) AccountPhotos.save(this, pendingPhotoSlot, bmp)
                }
                toast("Foto profil disimpan")
            } catch (_: Exception) { toast("Foto tidak bisa dibaca") }
            render()
        }
    }
    private val cameraPicker = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null && pendingPhotoSlot.isNotBlank()) {
            AccountPhotos.save(this, pendingPhotoSlot, bmp); toast("Foto profil disimpan"); render()
        }
    }
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFromUri(uri)
    }
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writeBackup(uri)
    }
    private val credentialLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            // Build 87: the credential screen paused this
            // activity, so onResume saw an old pausedAt and
            // auto-lock "Segera" locked the app again right
            // after a correct credential. Mark the unlock and
            // clear the pause stamp; onResume honours both.
            unlocked = true; credentialJustUnlocked = true; pausedAt = 0L
            clearPinAttempts()
            security("Buka kunci perangkat", true); afterUnlock(); render()
        } else security("Buka kunci perangkat", false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Build 87: explicit edge-to-edge on every Android
        // version (targetSdk 35 already forces it on 15+).
        // The shell pads itself by the window insets exactly
        // once; without this, older Android reserved the bar
        // space and the inset listener padded it a second
        // time. ADJUST_RESIZE plus decorFits=false delivers
        // the IME as an inset instead of also resizing the
        // window, so keyboard space is never counted twice.
        // Assumption for the manifest owner: if a
        // windowSoftInputMode is declared there it must stay
        // adjustResize, never adjustPan.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        SettingsPrefs.ensureFirstInstallLanguage(this)
        // Point 7: a recreate (colour/theme/text/language
        // change) restores the last page instead of dumping
        // the user back on Dashboard. Fresh launches have no
        // saved state and still open on Dashboard.
        if (savedInstanceState != null) {
            tab = savedInstanceState.getString("final_tab") ?: tab
            val savedStack = savedInstanceState.getStringArrayList("final_stack")
            if (savedStack != null) {
                stack.clear()
                savedStack.forEach { entry ->
                    val parts = entry.split("\u0001", limit = 2)
                    stack.addLast(parts[0] to (parts.getOrNull(1) ?: ""))
                }
            }
        }
        unlocked = !NewUiStore.hasPin(this)
        firstOpenRefreshPending = savedInstanceState == null
        applyAutoSleep()
        // Opening the app repairs the 07:00 alarm; the first
        // open also queues one full refresh through the core
        // coordinator (build 87), after PIN unlock when a PIN
        // is set. Resume and tab switches never refresh.
        RefreshCoordinator.ensureScheduled(this)
        applyRoute(intent)
        buildShell()
        if (unlocked) afterUnlock()
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyRoute(intent)
        if (unlocked) maybeRequestNotificationPermission()
        render()
    }

    /** Notification tap routing (build 87): the backup
     *  reminder lands on Cadangan, the test notification on
     *  the bell list. Applied before render, so a locked app
     *  shows the target right after PIN unlock. */
    private fun applyRoute(intent: Intent?) {
        when (intent?.getStringExtra(NotificationGate.EXTRA_ROUTE)) {
            NotificationGate.ROUTE_BACKUP -> {
                tab = "Cadangan"; stack.clear()
            }
            NotificationGate.ROUTE_NOTIFICATIONS -> {
                tab = "Dashboard"; stack.clear()
                stack.addLast("Notifikasi" to "")
            }
        }
    }

    /** POST_NOTIFICATIONS is asked only once the app is
     *  unlocked, never over the PIN screen (build 87). */
    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED)
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    private fun afterUnlock() {
        maybeRequestNotificationPermission()
        if (firstOpenRefreshPending) {
            firstOpenRefreshPending = false
            // Build 88: enqueue + snapshot capture reads every
            // account; keep it off the main thread so first
            // frame renders local data immediately. The poll
            // runnable picks the snapshot up within a second.
            val app = applicationContext
            Thread {
                try {
                    RefreshCoordinator.requestRefresh(
                        app, RefreshLogic.Trigger.FIRST_OPEN)
                } catch (_: Throwable) {
                    // Refresh failure never blocks the UI.
                }
            }.start()
        }
    }


    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("final_tab", tab)
        outState.putStringArrayList("final_stack",
            ArrayList(stack.map { it.first + "\u0001" + it.second }))
    }
    override fun onPause() {
        coordinatorHandler.removeCallbacks(coordinatorPollRunnable)
        super.onPause(); pausedAt = System.currentTimeMillis()
    }
    override fun onResume() {
        super.onResume()
        // Kunci otomatis: really re-lock after the chosen delay.
        // Never in the resume right after a correct device
        // credential (build 87), whatever the delay is.
        if (credentialJustUnlocked) credentialJustUnlocked = false
        else if (unlocked && NewUiStore.hasPin(this) && pausedAt > 0) {
            val limitMs = when (prefS("auto_lock", "Segera")) {
                "1 menit" -> 60_000L; "5 menit" -> 300_000L
                "15 menit" -> 900_000L; "30 menit" -> 1_800_000L
                else -> 0L
            }
            if (System.currentTimeMillis() - pausedAt >= limitMs) {
                unlocked = false; render()
            }
        }
        // Resume only repairs the alarm and re-renders local
        // data / coordinator progress. Login/add refresh is
        // started by the session proof itself, targeted to
        // that one account.
        RefreshCoordinator.ensureScheduled(this)
        coordinatorSnapshot = RefreshCoordinator.snapshot(this)
        coordinatorSnapshotKey = coordinatorSnapshot?.let {
            "${it.runId}:${it.done}/${it.total}:" +
                "${it.terminal}:${it.pendingRetries}"
        } ?: ""
        coordinatorHandler.removeCallbacks(coordinatorPollRunnable)
        coordinatorHandler.postDelayed(coordinatorPollRunnable, 1_000L)
        if (unlocked && pausedAt > 0) render()
    }

    /** Tidur otomatis (old setting): accounts untouched for
     *  7+ days and not pinned go to sleep on app open. */
    private fun applyAutoSleep() {
        try {
            applyAutoSleepLocked()
        } catch (_: Throwable) {
            // Legacy data must never crash app open.
        }
    }

    private fun applyAutoSleepLocked() {
        if (!SettingsPrefs.isAutoSleep(this)) return
        val limit = System.currentTimeMillis() - 7 * 86_400_000L
        accounts().forEach { a ->
            if (!a.meta.sleeping && !a.meta.pinned &&
                a.meta.lastOpenedAt in 1 until limit)
                AccountMetaStore.update(this, a.slot) { it.copy(sleeping = true) }
        }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) =
        Toast.makeText(this, UiText.tr(this, s), Toast.LENGTH_SHORT).show()
    private fun prefs(k: String, d: Boolean = false) = NewUiStore.bool(this, "final_$k", d)
    private fun setPref(k: String, v: Boolean) = NewUiStore.setBool(this, "final_$k", v)
    private fun prefS(k: String, d: String = "") = NewUiStore.str(this, "final_$k", d)
    private fun setPrefS(k: String, v: String) = NewUiStore.setStr(this, "final_$k", v)

    private fun bg(colors: IntArray, radius: Int = 18, stroke: Int = 0): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = dp(radius).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }
    private fun cardBg() = bg(intArrayOf(tint(0.94f), tint(0.80f)), 18, tint(0.62f))
    private fun text(s: String, size: Int = 16, bold: Boolean = false, color: Int = navy, gravity: Int = Gravity.START): TextView =
        textImpl(s, size, bold, color, gravity, translate = true)
    /** User data (account name, email, label, file name) is
     *  shown exactly as stored, never translated: a label
     *  named "Kerja" stays "Kerja" in English mode. */
    private fun textRaw(s: String, size: Int = 16, bold: Boolean = false, color: Int = navy, gravity: Int = Gravity.START): TextView =
        textImpl(s, size, bold, color, gravity, translate = false)
    private fun textImpl(s: String, size: Int, bold: Boolean, color: Int, gravity: Int, translate: Boolean): TextView =
        TextView(this).apply {
            text = if (translate) UiText.tr(this@FinalUiActivity, s) else s; textSize = size * SettingsPrefs.textScale(this@FinalUiActivity); setTextColor(color); this.gravity = gravity
            typeface = when { size == 24 -> Fonts.bold(this@FinalUiActivity); bold || size == 16 -> Fonts.semiBold(this@FinalUiActivity); else -> Fonts.regular(this@FinalUiActivity) }
            // Build 91: font padding wajib hidup, false motong
            // atas/bawah glyph di semua tombol/dropdown.
            includeFontPadding = true
        }
    /**
     * Build 92: komponen tombol DIBUAT ULANG dari nol atas
     * perintah user (hapus dulu lalu buat lagi biar utuh).
     * Helper lama (row/TextView + minimumHeight hasil ukur
     * fontMetrics + padding vertikal) dibuang: tinggi jadi
     * berlebih, isi naik ke atas, sudut bawah tampak
     * kepotong di semua halaman/dialog/dropdown.
     * Komponen baru: FrameLayout tinggi EXACT terukur dari
     * dp x skala teks, background segar empat sudut
     * membulat, isi LinearLayout MATCH_PARENT gravity
     * CENTER tanpa baseline alignment, padding simetris
     * horizontal saja, clip mati. Tinggi dipaksa di
     * onMeasure supaya LayoutParams pemanggil (weight,
     * wrap) tidak bisa memotongnya lagi.
     */
    private fun appButtonHeightPx(heightDp: Int = 56): Int {
        // perintah user 04:39 WIB: semua tombol
        // kegedean. Kecilkan global di sumber bersama ini,
        // proporsional untuk semua pemanggil (dropdown,
        // primary, menu, baris toggle, navbar, input):
        // 52 jadi 44, 56 jadi 45, 64 jadi 52, 76 jadi 62.
        // Lantai 44dp menjaga target sentuh tetap layak,
        // pill kecil 28 jadi 26. Teks tidak dikecilkan,
        // jadi tidak ada teks kepotong.
        val shrunk = when {
            heightDp >= 44 -> (heightDp * 0.82f).toInt()
                .coerceAtLeast(44)
            heightDp >= 28 -> heightDp - 2
            else -> heightDp
        }
        val scale = (SettingsPrefs.textScale(this) *
            resources.configuration.fontScale).coerceIn(1f, 1.6f)
        return (dp(shrunk) * scale).toInt()
    }
    private fun exactHeightFrame(heightPx: Int): FrameLayout =
        object : FrameLayout(this@FinalUiActivity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                super.onMeasure(widthSpec,
                    MeasureSpec.makeMeasureSpec(heightPx,
                        MeasureSpec.EXACTLY))
                // Build 95: tinggi terukur dipaksa persis
                // heightPx. Sebelumnya parent row ber-weight
                // + topMargin mengalokasikan lebih pendek
                // dari tombol, sudut bawah kepotong rata di
                // dropdown/grid/time pill (tombol full-width
                // di col utuh). Margin atas sekarang di row,
                // bukan di tombol.
                setMeasuredDimension(measuredWidth, heightPx)
            }
        }.apply { clipChildren = false; clipToPadding = false }
    private fun appButton(
        label: String,
        iconRes: Int = 0,
        filled: Boolean = false,
        danger: Boolean = false,
        enabled: Boolean = true,
        heightDp: Int = 56,
        textSp: Int = 16,
        radiusDp: Int = 16,
        chevron: Boolean = false,
        rawLabel: Boolean = false,
        vertical: Boolean = false,
        click: () -> Unit,
    ): FrameLayout {
        // radius ikut mengecil proporsional
        // dengan tinggi tombol yang baru.
        val radius = (radiusDp * 0.8f).toInt().coerceAtLeast(10)
        val b = exactHeightFrame(appButtonHeightPx(heightDp)).apply {
            background = when {
                filled && !enabled -> bg(intArrayOf(tint(0.45f), tint(0.35f)), radius)
                filled && danger -> bg(intArrayOf(Color.rgb(232, 70, 80), red), radius)
                filled -> bg(intArrayOf(blue, blueDark), radius)
                danger -> if (darkMode) bg(intArrayOf(
                        Color.rgb(74, 22, 30), Color.rgb(58, 16, 24)),
                        radius, Color.rgb(150, 52, 64))
                    else bg(intArrayOf(Color.rgb(255, 235, 237),
                        Color.rgb(255, 220, 224)), radius,
                        Color.rgb(245, 180, 188))
                else -> bg(intArrayOf(tint(0.94f), tint(0.80f)), radius, tint(0.62f))
            }
            isEnabled = enabled; isClickable = true
            setOnClickListener { if (isEnabled) click() }
        }
        // Build 93: sel grid aksi ikon di atas teks. Horizontal
        // di sel 1/3 lebar menyisakan teks +-48dp, label Inggris
        // wrap dua baris berantakan dan sudut bawah tampak rata.
        val inner = (if (vertical) col().apply {
            gravity = Gravity.CENTER
        } else row(Gravity.CENTER)).apply {
            setPadding(dp(if (vertical) 5 else 8), 0,
                dp(if (vertical) 5 else 8), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val fg = when {
            filled -> Color.WHITE
            danger -> red
            else -> blue
        }
        if (iconRes != 0) inner.addView(icon(iconRes, 20, fg).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                .apply {
                    if (vertical) bottomMargin = dp(3)
                    else rightMargin = dp(6)
                } })
        inner.addView((if (rawLabel)
            textRaw(label, textSp, true, if (filled || danger) fg else navy,
                Gravity.CENTER)
        else text(label, textSp, true, if (filled || danger) fg else navy,
            Gravity.CENTER)).apply {
            // Build 95: teks wrap, grup ikon+teks di
            // tengah. Weight 1f lama bikin ikon nempel
            // kiri dan teks tengah sisa ruang (kejauhan).
            layoutParams = if (vertical) LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            else LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            // Build 93: dropdown + sel grid satu baris utuh,
            // tidak wrap "Lab/el" / "Manage labels".
            maxLines = if (chevron || vertical) 1 else 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (chevron) inner.addView(icon(R.drawable.ic_chev_down, 16, blue).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
                .apply { leftMargin = dp(2) } })
        b.addView(inner)
        return b
    }
    private fun icon(res: Int, size: Int = 24, tint: Int = blue): ImageView = ImageView(this).apply {
        setImageResource(res); setColorFilter(tint); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        // Decorative by default; icon-only buttons set a
        // contentDescription on their clickable container.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private fun describe(view: View, label: String) {
        view.contentDescription = UiText.tr(this, label)
    }
    private fun row(gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; this.gravity = gravity
        // Build 92: baseline alignment menggeser isi tombol
        // ke atas dan mengabaikan gravity vertikal.
        isBaselineAligned = false
        clipChildren = false; clipToPadding = false
    }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private fun add(parent: LinearLayout, child: View, top: Int = 0, weight: Float = 0f) {
        val p = LinearLayout.LayoutParams(
            if (weight > 0) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        p.topMargin = dp(top); parent.addView(child, p)
    }
    private fun spacer(parent: LinearLayout, h: Int) = parent.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))
    private fun dividerV(height: Int = 36) = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(height)).apply { leftMargin = dp(12); rightMargin = dp(12) }
    }
    private fun dividerH(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(tint(0.70f)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(8) })
    }

    private fun buildShell() {
        val root = col().apply {
            background = bg(intArrayOf(tint(0.90f), tint(0.76f), tint(0.88f)), 0)
        }
        val header = row().apply { setPadding(dp(18), dp(14), dp(18), dp(8)) }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark); layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        })
        header.addView(text("MuseSpace", 24, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) }
        })
        // Build 73: lonceng dikecilkan atas perintah user
        // 24 Des 04:10 WIB (terlalu besar): lingkaran 42dp,
        // ikon 22dp, titik merah 8dp, sejajar logo/nama.
        val bellWrap = FrameLayout(this).apply {
            // 48dp touch target, 42dp circle visual (build 73 size kept).
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            isClickable = true
            setOnClickListener { go("Notifikasi") }
        }
        describe(bellWrap, "Notifikasi")
        bellWrap.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.argb(90, 255, 255, 255))
                setStroke(dp(1), navy)
            }
            layoutParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)
        })
        bellWrap.addView(icon(R.drawable.ic_bell, 22, navy).apply {
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        })
        bellDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(red) }
            layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6); rightMargin = dp(6)
            }
            visibility = View.GONE
        }
        bellWrap.addView(bellDot)
        header.addView(bellWrap)
        root.addView(header)
        val scroll = ScrollView(this).apply {
            isFillViewport = true; clipToPadding = false
        }
        shellScroll = scroll
        content = col().apply { setPadding(dp(18), dp(6), dp(18), dp(18)) }
        scroll.addView(content)
        // Pull-down queues one full refresh through the core
        // coordinator (build 87); the snapshot keeps previous
        // figures on screen until the cycle lands.
        val swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(blue)
            isEnabled = false
            setOnRefreshListener {
                isRefreshing = false
                if (unlocked) {
                    RefreshCoordinator.requestRefresh(
                        this@FinalUiActivity,
                        RefreshLogic.Trigger.PULL_DOWN)
                    coordinatorSnapshot =
                        RefreshCoordinator.snapshot(this@FinalUiActivity)
                    render()
                }
            }
        }
        swipe.addView(scroll)
        swipeRefresh = swipe
        root.addView(swipe, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        nav = row().apply {
            background = cardBg(); setPadding(dp(8), dp(8), dp(8), dp(8))
            // Build 87: wrap height with a 76dp minimum. The
            // exact 76dp clipped the label and indicator at
            // large text sizes.
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                appButtonHeightPx(76)).apply {
                leftMargin = dp(14); rightMargin = dp(14); bottomMargin = dp(12)
            }
        }
        root.addView(nav)
        // Window insets, applied exactly once (build 87):
        // root takes status/cutout on top and sides plus the
        // navigation bar at the bottom, so the header and
        // navbar never collide with system bars. The IME
        // excess over the navigation bar pads only the
        // scroll viewport: the keyboard covers the navbar
        // (normal) while inputs stay scrollable above it,
        // and no space is reserved twice.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.ime())
            navBarBottomPx = bars.bottom
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            scroll.setPadding(0, 0, 0, maxOf(0, ime.bottom - bars.bottom))
            insets
        }
        setContentView(root)
        androidx.core.view.ViewCompat.requestApplyInsets(root)
    }

    private fun unreadCount(): Int =
        NewUiStore.list(this, "final_notifications").count { !it.optBoolean("read") }

    private fun renderNav() {
        bellDot?.visibility = if (unreadCount() > 0) View.VISIBLE else View.GONE
        nav.removeAllViews()
        // Design final: rumah, orang, database, gear.
        val items = listOf(
            Triple("Dashboard", R.drawable.ic_home, "Dashboard"),
            Triple("Akun", R.drawable.ic_person, "Akun"),
            Triple("Cadangan", R.drawable.ic_database, "Cadangan"),
            Triple("Pengaturan", R.drawable.ic_gear, "Pengaturan"))
        for ((name, res, target) in items) {
            val active = tab == name
            val item = col().apply {
                gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(4), dp(4), dp(4), dp(2))
                isClickable = true; isSelected = active
                setOnClickListener { tab = name; stack.clear(); render() }
            }
            describe(item, name)
            item.addView(icon(res, 24, if (active) blue else navy))
            item.addView(text(name, 12, active, if (active) blue else navy, Gravity.CENTER).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            item.addView(View(this).apply {
                setBackgroundColor(if (active) blue else Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(3)).apply { topMargin = dp(4) }
            })
            nav.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun go(page: String, arg: String = "") { stack.addLast(page to arg); render() }
    private fun back() { if (stack.isNotEmpty()) stack.removeLast(); render() }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (stack.isNotEmpty()) back() else super.onBackPressed() }

    private fun render() {
        renderNav(); content.removeAllViews()
        // Build 87: a new tab/page opens at the top; renders
        // of the same page (toggles, loading) keep position.
        val pageKey = tab + "|" + stack.joinToString("/") { it.first + ":" + it.second } +
            "|" + unlocked
        if (pageKey != lastPageKey) {
            lastPageKey = pageKey
            shellScroll?.post { shellScroll?.scrollTo(0, 0) }
        }
        accountsListBox = null; agentsListBox = null; backupListBox = null
        swipeRefresh?.isEnabled = unlocked
        if (!unlocked) { pageUnlock(); return }
        val (page, arg) = stack.lastOrNull() ?: (tab to "")
        // Tab switches and renders never refresh the server;
        // pull-down stays available while unlocked.
        swipeRefresh?.isEnabled = unlocked
        coordinatorSnapshot = RefreshCoordinator.snapshot(this)
        when (page) {
            "Dashboard" -> pageDashboard(); "Akun" -> pageAccounts(); "Cadangan" -> pageBackupHome()
            "Pengaturan" -> pageSettings(); "Notifikasi" -> pageNotifications()
            "JadwalReset" -> pageResetSchedule(); "TambahAkun" -> pageAddAccount()
            "KelolaFile" -> pageBackupFiles(); "PilihEkspor" -> pageExportChoice()
            "PasswordCadangan" -> pageBackupPassword(); "HasilCadangan" -> pageBackupResult()
            "KelolaLabel" -> pageLabels(arg); "GantiFoto" -> pagePhoto(arg); "LoginUlang" -> pageRelogin(arg); "AutoApprove" -> pageAutoApprove(arg)
            "NotifGroup" -> pageNotifGroup(); "PerAgen" -> pagePerAgent(); "PerKategori" -> pagePerCategory()
            "Suara" -> pageSoundVibrate(true); "Getar" -> pageSoundVibrate(false)
            "IsiNotif" -> pageNotifContent(); "JamTenang" -> pageQuiet(); "TesNotif" -> pageTestNotif()
            "ResetNotif" -> pageResetNotif(); "KeamananGroup" -> pageSecurityGroup(); "PIN" -> pagePin()
            "RiwayatKeamanan" -> pageSecurityHistory(); "DataGroup" -> pageDataGroup()
            "HapusData" -> pageDeleteAll(); "HasilHapus" -> pageDeleteResult(); "RiwayatHapus" -> pageDeleteHistory()
            "KeadaanGroup" -> pageStateGroup(); "Keadaan" -> pageAppState(); "Baterai" -> pageBattery()
            "PemeriksaanTidur" -> pageSleepCheck(); "PemeriksaanGagal" -> pageFailedCheck()
            "PengaturanTambahan" -> pageExtraSettings()
            "BantuanGroup" -> pageHelpGroup(); "Bantuan" -> pageHelpGroup(); "FAQ" -> pageFaq()
            "CatatanRilis" -> pageReleaseNotes()
            "Privasi" -> pageInfo("Privasi", privacySections())
            "Ketentuan" -> pageInfo("Ketentuan", termsSections())
            "SumberTerbuka" -> pageOpenSource(); "Tentang" -> pageAbout()
            else -> pageDashboard()
        }
    }

    /** Derivative title: circle back button, divider, title 24. */
    private fun title(s: String, backable: Boolean = stack.isNotEmpty()) {
        if (!backable) { add(content, text(s, 24, true)); spacer(content, 14); return }
        val r = row()
        // Build 95: tombol kembali persis gaya tombol
        // notifikasi (lingkaran 42dp argb90 + stroke navy,
        // ikon navy) di semua halaman, mode gelap/terang.
        val backBtn = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            isClickable = true; setOnClickListener { back() }
            addView(View(this@FinalUiActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(90, 255, 255, 255))
                    setStroke(dp(1), navy)
                }
                layoutParams = FrameLayout.LayoutParams(
                    dp(42), dp(42), Gravity.CENTER)
            })
            addView(icon(R.drawable.ic_back, 22, navy).apply {
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            })
        }
        describe(backBtn, "Kembali")
        r.addView(backBtn); r.addView(dividerV()); r.addView(text(s, 24, true))
        add(content, r); spacer(content, 14)
    }
    private fun card(parent: LinearLayout = content, top: Int = 0): LinearLayout {
        val c = col().apply { background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14)) }
        add(parent, c, top); return c
    }
    /** Section card header: icon 24 + card title 24 + chevron. */
    private fun sectionHeader(parent: LinearLayout, iconRes: Int, titleText: String,
                              chevron: Boolean = false, collapsed: Boolean = false,
                              iconTint: Int = blue,
                              click: (() -> Unit)? = null) {
        val r = row()
        r.addView(icon(iconRes, 24, iconTint))
        r.addView(text(titleText, 24, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(10) }
        })
        if (chevron) r.addView(icon(
            if (collapsed) R.drawable.ic_chev else R.drawable.ic_chev_down, 20, blue))
        if (click != null) { r.isClickable = true; r.setOnClickListener { click() } }
        parent.addView(r)
    }
    private fun menuCard(iconRes: Int, title: String, subtitle: String = "",
                         chevron: Boolean = true, iconTint: Int = blue,
                         click: () -> Unit) {
        val c = exactHeightFrame(
            appButtonHeightPx(if (subtitle.isBlank()) 64 else 76)).apply {
            background = bg(intArrayOf(tint(0.94f), tint(0.80f)), 14, tint(0.62f)); isClickable = true
            setOnClickListener { click() }
        }
        val inner = row().apply {
            setPadding(dp(12), 0, dp(10), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        inner.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40),
                ViewGroup.LayoutParams.MATCH_PARENT)
            addView(icon(iconRes, 20, iconTint).apply {
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20),
                    Gravity.CENTER) })
        })
        inner.addView(dividerV())
        val texts = col().apply { gravity = Gravity.CENTER_VERTICAL }
        texts.addView(text(title, 16, true))
        if (subtitle.isNotBlank()) texts.addView(text(subtitle, 12, false, muted).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        inner.addView(texts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        if (chevron) inner.addView(icon(R.drawable.ic_chev, 20, blue))
        c.addView(inner)
        content.addView(c, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })
    }
    private fun primary(label: String, top: Int = 14, enabled: Boolean = true,
                        iconRes: Int = 0, danger: Boolean = false, click: () -> Unit) {
        val b = appButton(label, iconRes, filled = true, danger = danger,
            enabled = enabled, click = click)
        content.addView(b, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(top) })
    }
    private fun secondary(label: String, top: Int = 8, danger: Boolean = false,
                          iconRes: Int = 0, click: () -> Unit) {
        val b = appButton(label, iconRes, danger = danger, click = click)
        content.addView(b, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(top) })
    }
    private fun input(hint: String, value: String = "", password: Boolean = false,
                      numeric: Boolean = false): EditText =
        EditText(this).apply {
            this.hint = UiText.tr(this@FinalUiActivity, hint); setText(value); textSize = 16f * SettingsPrefs.textScale(this@FinalUiActivity); setTextColor(navy)
            setHintTextColor(muted); typeface = Fonts.regular(this@FinalUiActivity)
            background = cardBg(); setPadding(dp(16), 0, dp(16), 0)
            gravity = Gravity.CENTER_VERTICAL
            inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                numeric -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> InputType.TYPE_CLASS_TEXT
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx())
                .apply { topMargin = dp(8) }
        }
    /** Password field with lock icon and eye toggle. */
    private fun passwordField(hint: String, value: String = ""): Pair<LinearLayout, EditText> {
        val wrap = row().apply {
            background = cardBg(); setPadding(dp(16), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx())
                .apply { topMargin = dp(8) }
        }
        wrap.addView(icon(R.drawable.ic_lock, 24, blue))
        val field = EditText(this).apply {
            this.hint = UiText.tr(this@FinalUiActivity, hint); setText(value); textSize = 16f * SettingsPrefs.textScale(this@FinalUiActivity); setTextColor(navy)
            setHintTextColor(muted); typeface = Fonts.regular(this@FinalUiActivity)
            background = null; setPadding(dp(12), 0, dp(8), 0)
            gravity = Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        wrap.addView(field)
        var shown = false
        val eye = icon(R.drawable.ic_eye, 24, blue).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = UiText.tr(this@FinalUiActivity, "Tampilkan password")
            setOnClickListener {
                shown = !shown
                contentDescription = UiText.tr(this@FinalUiActivity,
                    if (shown) "Sembunyikan password" else "Tampilkan password")
                field.inputType = InputType.TYPE_CLASS_TEXT or
                    if (shown) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    else InputType.TYPE_TEXT_VARIATION_PASSWORD
                setImageResource(if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye)
                field.setSelection(field.text.length)
            }
        }
        wrap.addView(eye)
        return wrap to field
    }
    private fun searchField(hint: String, value: String, onChange: (String) -> Unit): LinearLayout {
        val wrap = row().apply {
            background = cardBg(); setPadding(dp(16), dp(6), dp(16), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx())
                .apply { topMargin = dp(8) }
        }
        wrap.addView(icon(R.drawable.ic_search, 24, muted))
        val field = EditText(this).apply {
            this.hint = UiText.tr(this@FinalUiActivity, hint); setText(value); textSize = 16f * SettingsPrefs.textScale(this@FinalUiActivity); setTextColor(navy)
            setHintTextColor(muted); typeface = Fonts.regular(this@FinalUiActivity)
            background = null; setPadding(dp(12), 0, dp(8), 0)
            gravity = Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_TEXT
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
            })
        }
        wrap.addView(field)
        return wrap
    }
    /** Custom switch matching the design (blue track, white knob). */
    private fun switchView(value: Boolean, label: String = "",
                           change: (Boolean) -> Unit): FrameLayout {
        var state = value
        // 48dp touch height; the 52x32 visual is unchanged.
        val outer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(48))
            isClickable = true
        }
        if (label.isNotBlank()) describe(outer, label)
        val track = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(52), dp(32), Gravity.CENTER)
        }
        outer.addView(track)
        fun paint() {
            track.background = bg(
                if (state) intArrayOf(blue, blueDark)
                else intArrayOf(tint(0.55f), tint(0.45f)), 16)
            track.removeAllViews()
            track.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26),
                    Gravity.CENTER_VERTICAL or if (state) Gravity.END else Gravity.START)
                    .apply { leftMargin = dp(3); rightMargin = dp(3) }
            })
            outer.isSelected = state
        }
        paint()
        outer.setOnClickListener { state = !state; paint(); change(state) }
        return outer
    }
    /** Custom checkbox matching the design. */
    private fun checkView(value: Boolean, change: (Boolean) -> Unit): FrameLayout {
        var state = value
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); isClickable = true
        }
        fun paint() {
            box.removeAllViews()
            val inner = FrameLayout(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
                background = if (state) bg(intArrayOf(blue, blue), 7)
                    else bg(intArrayOf(Color.WHITE, Color.WHITE), 7, line)
            }
            if (state) inner.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                layoutParams = FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER) })
            box.addView(inner)
        }
        paint()
        box.setOnClickListener { state = !state; paint(); change(state) }
        return box
    }
    private fun radioView(selected: Boolean): FrameLayout {
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        val ring = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE)
                setStroke(dp(2), if (selected) blue else line)
            }
        }
        if (selected) ring.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(blue) }
            layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
        })
        box.addView(ring)
        return box
    }
    private fun toggleRow(parent: LinearLayout, label: String, sub: String = "",
                          iconRes: Int = 0, value: Boolean, change: (Boolean) -> Unit) {
        val r = row()
        if (iconRes != 0) { r.addView(icon(iconRes, 24, blue)); r.addView(dividerV()) }
        val texts = col(); texts.addView(text(label, 16, true))
        if (sub.isNotBlank()) texts.addView(text(sub, 12, false, muted))
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(switchView(value, label, change))
        parent.addView(r, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx(64)))
    }
    private fun checkRow(parent: LinearLayout, label: String, sub: String = "",
                         iconRes: Int = 0, value: Boolean, rawLabel: Boolean = false,
                         change: (Boolean) -> Unit) {
        val r = row()
        if (iconRes != 0) { r.addView(icon(iconRes, 24, blue)); r.addView(dividerV()) }
        val texts = col()
        texts.addView(if (rawLabel) textRaw(label, 16, true) else text(label, 16, true))
        if (sub.isNotBlank()) texts.addView(text(sub, 12, false, muted))
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(checkView(value, change).apply { describe(this, label) })
        parent.addView(r, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx(64)))
    }
    private fun radioRow(parent: LinearLayout, label: String, sub: String = "",
                         iconRes: Int = 0, selected: Boolean, pick: () -> Unit) {
        val r = row().apply { isClickable = true; setOnClickListener { pick() } }
        if (iconRes != 0) { r.addView(icon(iconRes, 24, blue)); r.addView(dividerV()) }
        val texts = col(); texts.addView(text(label, 16, true))
        if (sub.isNotBlank()) texts.addView(text(sub, 12, false, muted))
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(radioView(selected).apply { describe(this, label) })
        parent.addView(r, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx(64)))
    }
    /** Solid pill, white text, per design. */
    private fun pill(s: String, color: Int): TextView =
        text(s, 12, true, Color.WHITE, Gravity.CENTER).apply {
            background = bg(intArrayOf(color, color), 20)
            setPadding(dp(12), 0, dp(12), 0); maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, appButtonHeightPx(28))
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    private fun lightPill(s: String, raw: Boolean = false): TextView =
        (if (raw) textRaw(s, 12, true, navy, Gravity.CENTER)
        else text(s, 12, true, navy, Gravity.CENTER)).apply {
            background = bg(intArrayOf(tint(0.84f), tint(0.76f)), 20)
            setPadding(dp(12), 0, dp(12), 0); maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, appButtonHeightPx(28))
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    private fun statusPill(status: String): TextView = pill(
        if (status == "Mati") "Mati" else status,
        when (status) {
            "Aktif" -> green; "Tidur" -> greyPill
            else -> red
        }).apply {
        setPadding(dp(8), 0, dp(8), 0)
        // Build 87: fixed 12sp like every other pill. The
        // 9-12sp autosize broke the 24/16/12 rule and made
        // pill text sizes differ between rows; the pill
        // width wraps instead of squeezing the text.
    }
    /** Privacy mode masks token figures (old setting). */
    private fun tokenText(a: Acc): String =
        // Build 87 (verdict 17:43 WIB): the last valid token
        // figure stays on screen explicitly. A failed or
        // pending read never blanks valid data to a strip;
        // the strip means no figure was ever read.
        if (SettingsPrefs.isPrivacyMode(this)) "•••"
        else if (statusOf(a) != "Aktif") "—"
        else a.meta.tokensLeft?.takeIf { it.isNotBlank() } ?: "—"
    private fun emptyState(title: String, sub: String = "", iconRes: Int = R.drawable.ic_bell) {
        val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(icon(iconRes, 24, blue)); spacer(c, 10)
        c.addView(text(title, 16, true, navy, Gravity.CENTER))
        if (sub.isNotBlank()) c.addView(text(sub, 12, false, muted, Gravity.CENTER))
    }
    /** Custom dropdown panel (card list), not a system popup. */
    private fun dropdown(label: String, options: List<String>, current: String,
                         rawOptions: Boolean = false,
                         pick: (String) -> Unit): FrameLayout {
        val b = appButton(label, chevron = true, textSp = 14, heightDp = 52) {
            val dialog = Dialog(this)
            val panel = col().apply {
                background = bg(intArrayOf(tint(0.95f), tint(0.84f)), 18, line)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                clipChildren = false; clipToPadding = false
            }
            panel.addView(text(label, 16, true))
            options.forEach { option ->
                val r = row().apply {
                    isClickable = true; setPadding(dp(4), 0, dp(4), 0)
                    setOnClickListener { dialog.dismiss(); pick(option) }
                }
                r.addView((if (rawOptions && option != "Semua label")
                    textRaw(option, 16, option == current,
                        if (option == current) blue else navy)
                else text(option, 16, option == current,
                    if (option == current) blue else navy)).apply {
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    gravity = Gravity.CENTER_VERTICAL })
                if (option == current) r.addView(icon(R.drawable.ic_radio_filled, 24, blue))
                panel.addView(r, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
            }
            dialog.setContentView(ScrollView(this).apply {
                clipToPadding = false; clipChildren = false
                setPadding(0, 0, 0, navBarBottomPx)
                addView(panel)
            })
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dialog.show()
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.86).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        return b
    }
    /** Custom gradient dialog; no native black popup anywhere. */
    private fun appDialog(titleText: String, body: View?, positive: String,
                          danger: Boolean = false, action: () -> Unit) {
        val dialog = Dialog(this)
        val panel = col().apply {
            background = bg(intArrayOf(tint(0.95f), tint(0.80f)), 18, line)
            // Build 68: padding bawah cukup supaya tombol
            // Batal/Impor utuh, tidak kepotong sudut dialog
            // (bukti screenshot user 12:24 WIB).
            setPadding(dp(20), dp(18), dp(20), dp(24))
            clipChildren = false; clipToPadding = false
        }
        panel.addView(text(titleText, 24, true))
        if (body != null) panel.addView(body)
        val buttons = row().apply { clipChildren = false; clipToPadding = false }
        buttons.addView(appButton("Batal") { dialog.dismiss() },
            LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(8) })
        buttons.addView(appButton(positive, filled = true,
            danger = danger) { dialog.dismiss(); action() },
            LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(buttons, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(14) })
        dialog.setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            // Build 87: bottom padding is the design 4dp plus
            // the navigation-bar inset, applied once here.
            // The dialog window keeps its own IME resize, so
            // keyboard space is not padded a second time.
            setPadding(0, 0, 0, dp(4) + navBarBottomPx)
            addView(panel)
        })
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    private fun confirmDialog(titleText: String, message: String, positive: String,
                              danger: Boolean = false, action: () -> Unit) {
        appDialog(titleText, text(message, 16, false, navy).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        }, positive, danger, action)
    }

    private data class Acc(val slot: String, val name: String, val meta: AccountMeta)
    private fun accounts(): List<Acc> =
        AccountStore.load(this).map { Acc(it.first, it.second, AccountMetaStore.get(this, it.first)) }
    /** What Dashboard/Accounts render: the frozen snapshot
     *  while a read run is active, live data otherwise. */
    private fun displayAccounts(): List<Acc> =
        coordinatorSnapshot?.accounts?.map {
            Acc(it.slot, it.name, it.meta)
        } ?: accounts()
    /** Real email when recorded; never swaps name and email. */
    private fun emailOf(a: Acc): String {
        coordinatorSnapshot?.accounts
            ?.firstOrNull { it.slot == a.slot }?.email?.let { return it }
        val stored = a.meta.email?.takeIf { it.isNotBlank() }
            ?: prefS("email_${a.slot}").takeIf { it.isNotBlank() }
        if (stored != null) return stored
        // Build 76 jalur awal 1.6.0: akun yang namanya
        // sendiri alamat email (mapEntry build 54 mengambil
        // email dari nama ber-@) tampil emailnya, bukan
        // belum terbaca.
        if (a.name.contains("@")) return a.name.trim().lowercase()
        return ""
    }
    private fun displayName(a: Acc): String =
        if (a.name.contains("@") && a.meta.email.isNullOrBlank() &&
            prefS("email_${a.slot}").isBlank())
            a.name.substringBefore("@") else a.name
    private fun statusOf(a: Acc): String = when {
        a.meta.sleeping -> "Tidur"
        coordinatorSnapshot?.accounts
            ?.firstOrNull { it.slot == a.slot } != null ->
            coordinatorSnapshot!!.accounts
                .first { it.slot == a.slot }.status
        else -> when (AccountMetaStore.statusOf(this, a.slot)) {
            AccountStatus.ACTIVE -> "Aktif"
            AccountStatus.SLEEPING -> "Tidur"
            AccountStatus.NOT_LOGGED_IN -> "Mati"
        }
    }
    /** Bacaan basi: lebih dari 1 jam atau reset sudah lewat. */
    private fun isStale(a: Acc): Boolean {
        if (a.meta.usageReadAt <= 0L) return false
        if (System.currentTimeMillis() - a.meta.usageReadAt > 3_600_000L)
            return true
        val cal = resetCalendar(a) ?: return false
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return cal.before(today)
    }
    private fun resetPast(a: Acc): Boolean {
        val cal = resetCalendar(a) ?: return false
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return cal.before(today)
    }
    private fun tokenValue(s: String?): Double? {
        if (s.isNullOrBlank()) return null
        val m = Regex("""([\d]+(?:[.,][\d]+)?)\s*([KMB])?""", RegexOption.IGNORE_CASE)
            .find(s.trim()) ?: return null
        val base = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
        return when (m.groupValues[2].uppercase()) {
            "K" -> base / 1_000_000.0
            "M" -> base / 1_000.0
            else -> base
        }
    }
    private fun formatB(v: Double): String = when {
        v >= 100 -> "${v.toInt()}B"
        v % 1.0 == 0.0 -> "${v.toInt()}B"
        // penurunan presisi di bawah 1B tampil
        // apa adanya, tidak dibulatkan jadi 0.0B.
        v < 1.0 -> String.format(Locale.US, "%.2fB", v)
            .replace(Regex("0+B$"), "B")
            .replace(".B", "B")
        else -> String.format(Locale.US, "%.1fB", v)
    }
    private val monthNamesId: List<String> get() =
        if (UiText.english(this))
            listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun",
                "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        else
            listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
                "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
    /** Parses weeklyReset ("9 Des", "Dec 9", ISO) to next date. */
    private fun resetCalendar(a: Acc): Calendar? {
        // Build 87: a stored reset date stays visible even
        // when the latest read failed or has no timestamp;
        // only a missing date is a strip.
        val raw = a.meta.weeklyReset?.trim().orEmpty()
        if (raw.isBlank()) return null
        val now = Calendar.getInstance()
        // ISO forms first.
        for (p in listOf("yyyy-MM-dd HH:mm", "yyyy-MM-dd", "dd/MM/yyyy")) try {
            val d = SimpleDateFormat(p, Locale.US).parse(raw) ?: continue
            return Calendar.getInstance().apply { time = d }
        } catch (_: Exception) {}
        val monthMap = mapOf(
            "jan" to 0, "feb" to 1, "mar" to 2, "apr" to 3, "mei" to 4, "may" to 4,
            "jun" to 5, "jul" to 6, "agu" to 7, "aug" to 7, "sep" to 8,
            "okt" to 9, "oct" to 9, "nov" to 10, "des" to 11, "dec" to 11)
        val lower = raw.lowercase()
        val month = monthMap.entries.firstOrNull { lower.contains(it.key) }?.value ?: return null
        val day = Regex("""\d{1,2}""").find(raw)?.value?.toIntOrNull() ?: return null
        if (day !in 1..31) return null
        // Build 68: tahun reset ditentukan dari waktu bacaan,
        // bukan digeser ke tahun depan bila sudah lewat.
        // Reset 22 Des yang dibaca sebelum 22 Des dan dilihat
        // 23 Des harus tampil basi/strip dan dibaca ulang,
        // bukan menyamar jadi reset mendatang tahun depan.
        // Reset Jan yang dibaca akhir Des memang tahun depan.
        val readCal = Calendar.getInstance().apply {
            timeInMillis = if (a.meta.usageReadAt > 0L) a.meta.usageReadAt
                else System.currentTimeMillis()
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val cal = Calendar.getInstance().apply {
            set(readCal.get(Calendar.YEAR), month, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis < readCal.timeInMillis - 86_400_000L)
            cal.add(Calendar.YEAR, 1)
        return cal
    }
    private fun resetDate(a: Acc): String {
        if (statusOf(a) != "Aktif") return "—"
        if (resetPast(a)) return "—"
        val cal = resetCalendar(a) ?: return "—"
        return "${cal.get(Calendar.DAY_OF_MONTH)} ${monthNamesId[cal.get(Calendar.MONTH)]}"
    }
    private fun avatar(a: Acc, size: Int = 48): View {
        val bmp = try { AccountPhotos.bitmap(this, a.slot, a.meta) } catch (_: Exception) { null }
        if (bmp != null) return ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            clipToOutline = true
        }
        return text(displayName(a).take(1).uppercase(), 16, true, Color.WHITE, Gravity.CENTER).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(blue) }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); gravity = Gravity.CENTER
        }
    }
    private var pendingLockedAccount: Acc? = null
    private var pendingLockedLoginKind = ""
    private val accountCredentialLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val a = pendingLockedAccount; pendingLockedAccount = null
            val kind = pendingLockedLoginKind; pendingLockedLoginKind = ""
            if (r.resultCode == RESULT_OK && a != null) openSessionNow(a, kind)
            else if (a != null) toast("Akun tetap terkunci")
        }
    private fun openSession(a: Acc, loginKind: String = "") {
        // Build 87: every door into a Perlu login account
        // carries kind LOGIN (LOGIN_KIND_RELOGIN), including
        // Buka chat and notification taps that used to pass
        // no kind and were treated as a plain chat open.
        val kind = if (loginKind.isBlank() && statusOf(a) == "Mati")
            MuseSessionActivity.LOGIN_KIND_RELOGIN else loginKind
        if (a.meta.lockAccount) {
            val km = getSystemService(KeyguardManager::class.java)
            val intent = km?.createConfirmDeviceCredentialIntent(
                "MuseSpace", "Buka kunci akun ${displayName(a)}")
            if (intent != null) {
                pendingLockedAccount = a
                pendingLockedLoginKind = kind
                accountCredentialLauncher.launch(intent); return
            }
            toast("Kunci perangkat belum aktif, akun tidak dibuka"); return
        }
        openSessionNow(a, kind)
    }
    private fun openSessionNow(a: Acc, loginKind: String = "") {
        val slot = AccountRegistry.slotById(a.slot) ?: run { toast("Akun tidak ditemukan"); return }
        AccountMetaStore.setLastOpened(this, a.slot)
        val intent = Intent().apply {
            component = android.content.ComponentName(packageName, slot.componentName)
            putExtra(MuseSessionActivity.EXTRA_SLOT_ID, a.slot)
            putExtra(MuseSessionActivity.EXTRA_NAME, a.name)
            putExtra(MuseSessionActivity.EXTRA_LOGIN_KIND, loginKind)
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        startActivity(intent)
    }
    /** Build 87 UI side of account deletion: identity data
     *  tied to the slot is removed with the account so a
     *  reused slot never inherits the old email or viewer
     *  binding. Core assumption: LoginIdentityStore should
     *  grow a clear(context, slotId) that owns this file;
     *  until then the UI removes the known file and the
     *  final_email pref, and calling both later is safe. */
    private fun clearAccountIdentity(a: Acc) {
        NewUiStore.remove(this, "final_email_${a.slot}")
        NewUiStore.remove(this, NotificationGate.agentSwitchKey(a.slot))
        NewUiStore.remove(this, "final_notif_agent_${a.name}")
        if (a.slot.matches(Regex("[A-Za-z0-9_-]+"))) {
            try {
                File(File(filesDir, "login-identity"), "${a.slot}.json").delete()
            } catch (_: Exception) { }
        }
    }
    private fun security(titleText: String, ok: Boolean) {
        NewUiStore.add(this, "final_security", JSONObject()
            .put("at", System.currentTimeMillis()).put("title", titleText).put("ok", ok))
    }
    private fun notifyEvent(category: String, account: String, detail: String) {
        NotificationGate.record(this, category, account, detail)
    }
    private fun formatTime(at: Long): String =
        if (at <= 0) "—" else SimpleDateFormat(
            if (UiText.english(this)) "d MMM yyyy HH:mm"
            else "d MMM yyyy HH.mm",
            if (UiText.english(this)) Locale.US else Locale("in", "ID"))
            .apply { timeZone = TimeZone.getTimeZone("Asia/Jakarta") }.format(Date(at)) + " WIB"
    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes byte"
    }

    // ---------- Pemakaian token: real local history ----------
    /**
     * Snapshots of remaining tokens per account, stored locally.
     * Usage in a period is the sum of real drops between
     * snapshots across ALL accounts; resets (increases) never
     * count as negative usage. No invented percentages.
     */
    private fun recordUsageSnapshot(accs: List<Acc>) {
        // Build 66: history is written by every successful
        // quota read (UsageHistoryStore, file based so checker
        // processes and this UI share it). Rendering only seeds
        // the baseline once from figures already in meta.
        UsageHistoryStore.seedFromMeta(this,
            accs.map { Triple(it.slot, it.meta.tokensLeft, it.meta.lastCheckAt) })
    }
    private fun usageHistory(): List<JSONObject> =
        // Build 71: usage is part of the same loading package.
        // While a run is active the card, chart, and breakdown
        // keep the last proven values; the new figures land in
        // the same final render as every other Dashboard number,
        // never as a half-read 0B or an empty chart.
        coordinatorSnapshot?.history ?: UsageHistoryStore.history(this)
    /** Per-account used tokens (B) between two timestamps. */
    private fun usageByAccount(from: Long, to: Long): Map<String, Double> {
        val history = usageHistory()
        if (history.size < 2) return emptyMap()
        val used = mutableMapOf<String, Double>()
        for (i in 1 until history.size) {
            val prev = history[i - 1]; val cur = history[i]
            val at = cur.optLong("at")
            if (at <= from || at > to) continue
            val prevPer = prev.optJSONObject("per") ?: continue
            val curPer = cur.optJSONObject("per") ?: continue
            val prevPrecise = prev.optJSONObject("precise")
            val curPrecise = cur.optJSONObject("precise")
            curPer.keys().forEach { slot ->
                if (prevPer.has(slot)) {
                    // penurunan dari balance mentah
                    // bila dua snapshot punya presisi. Balance
                    // satuan mikro-dolar, dikonversi ke B lewat
                    // rasio labelB per balance snapshot awal,
                    // jadi penurunan di bawah 1B tetap terukur
                    // walau label tampil masih 26B. Snapshot
                    // lama tanpa precise jatuh ke label kasar.
                    val p0 = prevPrecise?.optJSONObject(slot)
                    val p1 = curPrecise?.optJSONObject(slot)
                    val drop = if (p0 != null && p1 != null &&
                        p0.optDouble("balance") > 0.0 &&
                        p0.optDouble("labelB") > 0.0) {
                        (p0.optDouble("balance") -
                            p1.optDouble("balance")) *
                            p0.optDouble("labelB") /
                            p0.optDouble("balance")
                    } else {
                        prevPer.optDouble(slot) - curPer.optDouble(slot)
                    }
                    // Naik karena reset atau topup bukan
                    // pemakaian negatif, tidak dihitung.
                    if (drop > 0) used[slot] = (used[slot] ?: 0.0) + drop
                }
            }
        }
        return used
    }
    private inner class UsageChartView(
        private val values: List<Double>, private val labels: List<String>
    ) : View(this@FinalUiActivity) {
        private val gridPaint = Paint().apply {
            color = tint(0.62f); strokeWidth = dp(1).toFloat() }
        private val barPaint = Paint().apply { color = blue; isAntiAlias = true }
        private val labelPaint = Paint().apply {
            color = navy
            // 12sp with the app text scale, like every label.
            textSize = 12f * SettingsPrefs.textScale(this@FinalUiActivity) *
                resources.displayMetrics.scaledDensity
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Fonts.regular(this@FinalUiActivity)
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val fm = labelPaint.fontMetrics
            val labelH = (fm.descent - fm.ascent) + dp(8); val chartH = h - labelH
            val cols = labels.size.coerceAtLeast(1)
            val colW = w / cols
            for (r in 0..4) {
                val y = chartH * r / 4
                canvas.drawLine(0f, y, w, y, gridPaint)
            }
            for (c in 0..cols) canvas.drawLine(colW * c, 0f, colW * c, chartH, gridPaint)
            val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
            values.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val barH = (chartH * (v / max)).toFloat().coerceAtLeast(dp(4).toFloat())
                val left = colW * i + colW * 0.22f; val right = colW * (i + 1) - colW * 0.22f
                canvas.drawRoundRect(RectF(left, chartH - barH, right, chartH),
                    dp(4).toFloat(), dp(4).toFloat(), barPaint)
            }
            labels.forEachIndexed { i, label ->
                canvas.drawText(label, colW * i + colW / 2, h - dp(4) - fm.descent, labelPaint)
            }
        }
    }
    private fun usageCard(accs: List<Acc>) {
        recordUsageSnapshot(accs)
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val dayStart = cal.timeInMillis
        cal.set(Calendar.DAY_OF_MONTH, 1); val monthStart = cal.timeInMillis
        cal.timeInMillis = dayStart
        val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Senin = 0
        val weekStart = dayStart - dow * 86_400_000L
        val weekBy = usageByAccount(weekStart, now)
        val monthBy = usageByAccount(monthStart, now)
        val weekUsed = weekBy.values.sum(); val monthUsed = monthBy.values.sum()
        // Cakupan periode penuh bila snapshot tertua
        // sudah ada sebelum atau tepat di awal periode
        // (baseline) DAN ada bacaan di dalam periode.
        // Ringkasan juga tampil bila sudah ada penurunan
        // terukur di dalam periode: angkanya adalah
        // penurunan terukur sejauh ini dari snapshot app,
        // masa sebelum snapshot pertama tidak dikarang.
        // Nol tanpa cakupan penuh bukan bukti pemakaian
        // nol sejak awal periode, jadi tetap strip, bukan
        // 0B palsu. Server tidak punya riwayat historis.
        fun periodKnown(from: Long, to: Long = now): Boolean {
            val h = usageHistory()
            if (h.isEmpty()) return false
            val oldest = h.minOf { it.optLong("at") }
            if (oldest > from) return false
            return h.any { s ->
                val at = s.optLong("at")
                at > from && at <= to
            }
        }
        val weekKnown = periodKnown(weekStart) || weekUsed > 0.0
        val monthKnown = periodKnown(monthStart) || monthUsed > 0.0
        // Pill belum ada data selama belum ada penurunan
        // terukur DAN cakupan bulan belum penuh.
        val hasHistory = monthKnown || monthUsed > 0.0
        val currentTotal = accs.filter { it.meta.usageReadAt > 0L && statusOf(it) == "Aktif" }
            .sumOf { tokenValue(it.meta.tokensLeft) ?: 0.0 }

        val usage = card(content, 8)
        sectionHeader(usage, R.drawable.ic_chart, "Pemakaian token",
            chevron = true, collapsed = prefs("usage_collapsed")) {
            setPref("usage_collapsed", !prefs("usage_collapsed")); render()
        }
        if (prefs("usage_collapsed")) return
        spacer(usage, 10)
        val body = row(Gravity.TOP)
        // Left 30%: Minggu ini / Bulan ini statistics.
        val left = col()
        // Build 71: "Minggu ini" / "This week" stays on one
        // line at every text size. The left column keeps its
        // 30% share but never narrower than icon + the widest
        // label measured at the current text scale; the chart
        // gives up the difference instead of the label wrapping
        // or clipping. Text size itself is untouched.
        run {
            val paint = Paint().apply {
                typeface = Fonts.semiBold(this@FinalUiActivity)
                textSize = 16f * SettingsPrefs.textScale(this@FinalUiActivity) *
                    resources.displayMetrics.scaledDensity
            }
            val widest = maxOf(
                paint.measureText(UiText.tr(this, "Minggu ini")),
                paint.measureText(UiText.tr(this, "Bulan ini")))
            left.minimumWidth = dp(24 + 8 + 2) + kotlin.math.ceil(widest).toInt()
        }
        fun period(label: String, used: Double, known: Boolean) {
            val r = row(); r.addView(icon(R.drawable.ic_calendar, 24, blue))
            r.addView(text(label, 16, true).apply {
                maxLines = 1; setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(8) } })
            left.addView(r)
            left.addView(text(if (known) formatB(used) else "—", 16, true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(32); topMargin = dp(4) } })
            // Percent of (used + still remaining): never 100%
            // while tokens remain, never invented without history.
            val pctText = if (!known) "—" else if (used <= 0) "0%" else {
                // Build 71: percent of used + still remaining,
                // shown with its decimals so a real small usage
                // (1B of 760B = 0.13%) never reads as a fake 0%.
                // Truly zero usage above stays a plain 0%.
                val pct = (used / (used + currentTotal) * 100)
                    .coerceIn(0.0, if (currentTotal > 0) 99.9 else 100.0)
                val raw = if (pct < 0.1) String.format(Locale.US, "%.2f", pct)
                    else String.format(Locale.US, "%.1f", pct)
                val shown = if (UiText.english(this@FinalUiActivity)) raw
                    else raw.replace(".", ",")
                "$shown%"
            }
            left.addView((if (pctText == "—") lightPill("—") else pill(pctText, blue)).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(32); topMargin = dp(4) } })
        }
        period("Minggu ini", weekUsed, weekKnown)
        dividerH(left)
        period("Bulan ini", monthUsed, monthKnown)
        body.addView(left, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(dividerV(150).apply {
            (layoutParams as LinearLayout.LayoutParams).height =
                ViewGroup.LayoutParams.MATCH_PARENT
        })
        // Right 70%: monthly chart, last 6 months (Jul..Des now).
        val months = mutableListOf<Pair<String, Double>>()
        val mCal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        mCal.add(Calendar.MONTH, -5)
        repeat(6) {
            val start = mCal.timeInMillis
            val label = monthNamesId[mCal.get(Calendar.MONTH)]
            mCal.add(Calendar.MONTH, 1)
            val end = mCal.timeInMillis
            // bulan tanpa cakupan snapshot penuh
            // kosong jujur, bukan batang nol dan bukan
            // karangan masa lalu. Bulan berjalan boleh
            // menampilkan penurunan terukur sejauh ini.
            val measured = usageByAccount(start, minOf(end, now))
                .values.sum()
            val isCurrent = now in start until end
            months.add(label to if (periodKnown(start, minOf(end, now)) ||
                (isCurrent && measured > 0.0)) measured else 0.0)
        }
        val chartWrap = FrameLayout(this)
        chartWrap.addView(UsageChartView(months.map { it.second }, months.map { it.first }),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(170)))
        if (!hasHistory) {
            chartWrap.addView(lightPill("Belum ada data pemakaian").apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER)
            })
        }
        chartWrap.minimumHeight = dp(170)
        body.addView(chartWrap, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 70f))
        usage.addView(body)
        // Per-account breakdown when real usage exists.
        val breakdown = accs.map { a ->
            Triple(a, weekBy[a.slot] ?: 0.0, monthBy[a.slot] ?: 0.0)
        }.filter { it.second > 0 || it.third > 0 }
        if (breakdown.isNotEmpty()) {
            dividerH(usage)
            breakdown.forEach { (a, w, m) ->
                val r = row()
                r.addView(textRaw(displayName(a), 16, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                r.addView(text("Minggu ${formatB(w)}", 12, false, muted))
                r.addView(dividerV(24))
                r.addView(text("Bulan ${formatB(m)}", 12, false, muted))
                r.minimumHeight = dp(36)
                usage.addView(r, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    /** Build 87 PIN attempt limit: 5 wrong PINs lock PIN
     *  entry for 60 seconds. Count and deadline persist in
     *  prefs, so restarting the app does not reset them.
     *  The device credential stays available as the way in. */
    private fun pinLockedRemainingMs(): Long = maxOf(
        (prefS("pin_locked_until", "0").toLongOrNull() ?: 0L) -
            System.currentTimeMillis(),
        // Build 87: the store limiter (escalating lockout)
        // is authoritative alongside the UI counter.
        NewUiStore.pinLockRemainingMs(this))
    private fun clearPinAttempts() {
        setPrefS("pin_attempts", "0"); setPrefS("pin_locked_until", "0")
    }
    private fun verifyPin(pin: String): Boolean {
        if (pinLockedRemainingMs() > 0) return false
        if (NewUiStore.checkPin(this, pin)) {
            clearPinAttempts(); return true
        }
        val attempts = (prefS("pin_attempts", "0").toIntOrNull() ?: 0) + 1
        if (attempts >= 5) {
            setPrefS("pin_attempts", "0")
            setPrefS("pin_locked_until",
                (System.currentTimeMillis() + 60_000L).toString())
        } else setPrefS("pin_attempts", attempts.toString())
        return false
    }
    private fun pageUnlock() {
        title("PIN khusus app", false)
        val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(icon(R.drawable.ic_lock, 24, blue)); spacer(c, 10)
        c.addView(text("Masukkan PIN", 16, true, navy, Gravity.CENTER))
        spacer(c, 12)
        val remainingMs = pinLockedRemainingMs()
        val boxes = pinBoxes(c) { pin ->
            if (verifyPin(pin)) {
                unlocked = true; security("Buka kunci PIN", true)
                afterUnlock(); render()
            } else {
                security("Buka kunci PIN", false)
                toast(if (pinLockedRemainingMs() > 0)
                    "PIN terkunci sementara" else "PIN salah")
                render()
            }
        }
        if (remainingMs > 0) {
            boxes.forEach { it.isEnabled = false }
            spacer(c, 10)
            val seconds = (remainingMs + 999) / 1000
            c.addView(text(
                "Terlalu banyak percobaan. Coba lagi dalam $seconds detik",
                12, false, muted, Gravity.CENTER))
            coordinatorHandler.postDelayed({ if (!unlocked) render() },
                remainingMs + 100)
        }
        if (prefs("biometric") && biometricAvailable()) secondary(
            "Pakai kunci perangkat", 14, iconRes = R.drawable.ic_fingerprint) {
            val km = getSystemService(KeyguardManager::class.java)
            val intent = km?.createConfirmDeviceCredentialIntent("MuseSpace", "Buka kunci MuseSpace")
            if (intent != null) credentialLauncher.launch(intent)
            else toast("Kunci perangkat belum aktif")
        }
    }
    /** Six PIN boxes with auto-advance; submits when full. */
    private fun pinBoxes(parent: LinearLayout, onFull: (String) -> Unit): List<EditText> {
        val r = row(Gravity.CENTER)
        r.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
        val boxes = mutableListOf<EditText>()
        repeat(6) { i ->
            val box = EditText(this).apply {
                // 24sp with the app text scale, same as titles.
                textSize = 24f * SettingsPrefs.textScale(this@FinalUiActivity)
                setTextColor(navy); gravity = Gravity.CENTER
                typeface = Fonts.bold(this@FinalUiActivity)
                background = cardBg(); setPadding(dp(4), 0, dp(4), 0)
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                filters = arrayOf(android.text.InputFilter.LengthFilter(1))
                contentDescription =
                    UiText.tr(this@FinalUiActivity, "Digit PIN") + " ${i + 1}"
                // Build 87: boxes share the card width by
                // weight (max 48dp each) instead of a fixed
                // 318dp row that clipped the last box at
                // 360dp; height is a minimum, never exact.
                maxWidth = dp(48)
                layoutParams = LinearLayout.LayoutParams(
                    0, appButtonHeightPx(64), 1f).apply {
                    if (i > 0) leftMargin = dp(6) }
            }
            boxes.add(box); r.addView(box)
        }
        boxes.forEachIndexed { i, box ->
            box.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if ((s?.length ?: 0) == 1 && i < 5) boxes[i + 1].requestFocus()
                    val pin = boxes.joinToString("") { it.text.toString() }
                    if (pin.length == 6) onFull(pin)
                }
            })
            box.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_DEL &&
                    event.action == android.view.KeyEvent.ACTION_DOWN &&
                    box.text.isEmpty() && i > 0) { boxes[i - 1].requestFocus(); true } else false
            }
        }
        parent.addView(r)
        return boxes
    }
    private fun biometricAvailable(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        if (km?.isDeviceSecure != true) return false
        return packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_FACE) ||
            Build.VERSION.SDK_INT >= 29
    }

    /** Small loading indicator for Dashboard/Accounts while
     *  a read run is active; nothing is added when idle, so
     *  no trace or empty space remains afterwards. */
    private fun loadingRow(): LinearLayout? {
        val snap = coordinatorSnapshot ?: return null
        val r = row(Gravity.CENTER)
        r.addView(ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList =
                android.content.res.ColorStateList.valueOf(blue)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        })
        val label = text(
            "Memperbarui ${snap.done}/${snap.total} akun",
            12, true, blue).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { leftMargin = dp(8) }
        }
        loadingLabel = label
        r.addView(label)
        return r
    }
    private fun pageDashboard() {
        val head = row()
        head.addView(text("Dashboard", 24, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        loadingRow()?.let { head.addView(it) }
        add(content, head); spacer(content, 14)
        val accs = displayAccounts(); val totalToken = accs.sumOf { tokenValue(it.meta.tokensLeft) ?: 0.0 }
        val active = accs.count { statusOf(it) == "Aktif" }
        val relogin = accs.count { statusOf(it) == "Mati" }
        val sleeping = accs.count { statusOf(it) == "Tidur" }
        val grid = row()
        fun stat(parent: LinearLayout, label: String, value: String,
                 sub: String? = null, last: Boolean = false,
                 click: (() -> Unit)? = null) {
            val c = col().apply {
                background = cardBg(); setPadding(dp(12), dp(14), dp(12), dp(14))
                // Height wraps the text (mode teks Besar wraps the
                // label to two lines) instead of a fixed 92dp that
                // clipped the value; min 92dp keeps the design size.
                if (click != null) { isClickable = true; setOnClickListener { click() } }
            }
            c.addView(text(label, 16, false, navy)); c.addView(text(value, 24, true))
            if (sub != null) c.addView(text(sub, 12, false, muted))
            parent.addView(c, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (!last) rightMargin = dp(8) })
        }
        stat(grid, "Total akun", accs.size.toString()) { tab = "Akun"; stack.clear(); render() }
        // Build 66 totals, pola dashboard multi-akun
        // (ldjx7/lucaisgrowing/winter): sum what is already
        // read and say the coverage, never lock the figure
        // behind every account. Build 58 showed a strip until
        // ALL Aktif accounts were detected, so one unread
        // account hid the total forever. Cached readings stay
        // shown while refresh runs; strip only at zero read.
        // The 3s quota poll re-renders, so the total climbs
        // as the queue reads account by account.
        // Build 68 cakupan jujur: denominator total akun (34),
        // bukan subset Aktif (9 dari 9 membuat seolah lengkap).
        // Token hanya dihitung dari bacaan bertimestamp akun
        // Aktif; waktu baca terakhir ditampilkan, data lama
        // tidak disajikan seolah segar.
        // Build 87: sum every valid stored figure, whatever
        // the account status or last-read outcome. A failed
        // read must not blank valid token data (17:43 WIB).
        // Build 97: last valid figure stays visible; a
        // failed refresh never blanks it after 1 hour.
        val tokenRead = accs.filter {
            tokenValue(it.meta.tokensLeft) != null &&
                statusOf(it) == "Aktif"
        }
        val tokenSum = tokenRead.sumOf { tokenValue(it.meta.tokensLeft) ?: 0.0 }
        val privacy = SettingsPrefs.isPrivacyMode(this)
        // Build 70 perintah user 13:55 WIB: kartu Dashboard
        // cukup judul dan angka, tanpa keterangan tambahan.
        stat(grid, "Total token",
            if (privacy) "•••"
            else if (tokenRead.isNotEmpty()) formatB(tokenSum) else "—")
        val resetRead = accs.filter {
            resetCalendar(it) != null && !resetPast(it) &&
                statusOf(it) == "Aktif"
        }
        val nearest = resetRead
            .minByOrNull { resetCalendar(it)!!.timeInMillis }
        stat(grid, "Reset kuota", nearest?.let { resetDate(it) } ?: "—",
            last = true) { go("JadwalReset") }
        // All three stat cards share the tallest card's height,
        // so they stay sejajar at any text size without clipping.
        grid.post {
            var tallest = 0
            for (i in 0 until grid.childCount)
                tallest = maxOf(tallest, grid.getChildAt(i).height)
            if (tallest > 0) for (i in 0 until grid.childCount) {
                val lp = grid.getChildAt(i).layoutParams
                lp.height = tallest
                grid.getChildAt(i).layoutParams = lp
            }
        }
        add(content, grid)
        usageCard(accs)
        val status = card(content, 8); status.addView(text("Status akun", 16, true))
        val sr = row()
        listOf("Aktif" to active,
            "Mati" to relogin, "Tidur" to sleeping)
            .forEach { (label, count) ->
                val c = col().apply {
                    gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(8), dp(10), dp(8), dp(10))
                    isClickable = true
                    setOnClickListener { statusFilter = label; tab = "Akun"; stack.clear(); render() }
                }
                c.addView(text(count.toString(), 24, true, blue, Gravity.CENTER))
                c.addView(text(label, 16, false, navy, Gravity.CENTER))
                sr.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        status.addView(sr)
        // Disematkan always shown, grouped in one card.
        val pinned = accs.filter { it.meta.pinned }
        val pinCard = card(content, 8)
        sectionHeader(pinCard, R.drawable.ic_pin, "Disematkan (${pinned.size})",
            chevron = true, collapsed = pinnedCollapsed) {
            pinnedCollapsed = !pinnedCollapsed; render()
        }
        if (!pinnedCollapsed) {
            if (pinned.isEmpty()) {
                spacer(pinCard, 8)
                pinCard.addView(text("Belum ada akun disematkan", 16, false, muted))
            } else pinned.forEachIndexed { i, a ->
                if (i > 0) dividerH(pinCard)
                pinCard.addView(accountRowView(a))
            }
        }
        spacer(content, 16); add(content, text("Aksi cepat", 16, true))
        menuCard(R.drawable.ic_plus, "Tambah akun") { go("TambahAkun") }
        menuCard(R.drawable.ic_refresh, "Sinkronkan") { syncAll() }
        menuCard(R.drawable.ic_login, "Mati ($relogin)") {
            statusFilter = "Mati"; tab = "Akun"; stack.clear(); render() }
    }
    private fun syncAll() {
        // Build 87: manual sync queues every account, not
        // only slots with a probe cookie; the core reader
        // decides per account and keeps old verdicts on
        // ambiguous failures.
        val slots = accounts()
            .sortedByDescending { it.meta.pinned }
            .map { it.slot }
        if (slots.isEmpty()) {
            toast("Belum ada akun")
            return
        }
        val started = RefreshCoordinator.requestRefresh(
            this, RefreshLogic.Trigger.MANUAL, targetSlots = slots,
        )
        toast(
            if (started) "Membaca ${slots.size} akun dari server"
            else "Sinkronisasi gagal dijadwalkan",
        )
        coordinatorSnapshot = RefreshCoordinator.snapshot(this)
        render()
    }

    /** Account row inside a group card, two lines so the name
     *  and email get the full width and never truncate behind
     *  the status pill: line 1 avatar + name/email + titik tiga,
     *  line 2 status pill + token + divider + reset, with the
     *  token/reset divider in one aligned column on every row. */
    private fun accountRowView(a: Acc): LinearLayout {
        val c = col().apply { setPadding(dp(2), dp(8), dp(0), dp(8)) }
        val top = row()
        if (multiSelect) {
            top.addView(checkView(selectedSlots.contains(a.slot)) { v ->
                if (v) selectedSlots.add(a.slot) else selectedSlots.remove(a.slot)
                renderAccountsList()
            })
        }
        top.addView(avatar(a, 48))
        val texts = col().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
        }
        val nameRow = row()
        nameRow.addView(textRaw(displayName(a), 16, true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (a.meta.pinned) nameRow.addView(icon(R.drawable.ic_pin, 24, blue))
        texts.addView(nameRow)
        // Build 95: email kosong tidak tampil label apa pun.
        if (emailOf(a).contains("@")) texts.addView(
            textRaw(emailOf(a), 12, false, muted).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        a.meta.label?.takeIf { it.isNotBlank() }?.let {
            texts.addView(lightPill(it, raw = true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(4) } })
        }
        top.addView(texts)
        top.addView(icon(R.drawable.ic_more_vert, 24, navy).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = UiText.tr(this@FinalUiActivity, "Opsi akun")
            setOnClickListener { accountPanel(a) }
        })
        c.addView(top)
        val st = statusOf(a)
        val bottom = row().apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) }
        }
        // Indent under the name column (avatar 48 + margin
        // 12). Build 87 keeps the same indent in multi-select
        // instead of 108dp, which left almost no room for
        // the reset text. Pill and token widths wrap with a
        // minimum; reset takes the remaining width and
        // ellipsizes instead of clipping.
        bottom.addView(View(this), LinearLayout.LayoutParams(dp(60), 1))
        bottom.addView(statusPill(st).apply {
            minimumWidth = dp(84)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        bottom.addView(textRaw(tokenText(a), 16, true).apply {
            minimumWidth = dp(44)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { leftMargin = dp(6) }
            gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        bottom.addView(dividerV(36).apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = 0
            (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(12)
        })
        bottom.addView(text(
            if (resetPast(a)) "reset basi, dibaca ulang"
            else "reset ${resetDate(a)}", 12, false, muted).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        c.addView(bottom)
        // Point 5: card tap does nothing; opening chat is
        // only through the titik tiga panel. Multi-select
        // still toggles through its checkbox.
        c.isClickable = false
        return c
    }
    private fun pageAccounts() {
        recordUsageSnapshot(accounts())
        val head = row()
        head.addView(text("Akun", 24, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        head.addView(row(Gravity.CENTER).apply {
            // sekelas tombol lain yang dikecilkan.
            background = bg(intArrayOf(blue, blueDark), 19)
            setPadding(dp(12), dp(7), dp(12), dp(7)); isClickable = true
            setOnClickListener { go("TambahAkun") }
            addView(icon(R.drawable.ic_plus, 20, Color.WHITE))
            addView(text("Tambah akun", 16, true, Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(6) } })
        })
        loadingRow()?.let { head.addView(it) }
        add(content, head); spacer(content, 14)
        val accs = displayAccounts()
        // Ringkasan Akun Soft Icon: empat kolom sama lebar
        // (weight 1). Tiap kolom ikon lembut dalam lingkaran
        // warna kategori di atas, angka besar rata tengah
        // murni selebar kolom (tanpa titik menempel angka,
        // jadi semua angka segaris di posisi yang sama),
        // label kecil rata tengah di bawah. Garis pemisah
        // vertikal di antara kolom, latar putih sudut
        // membulat di tema terang.
        val summary = row(Gravity.CENTER_VERTICAL).apply {
            background = if (darkMode)
                bg(intArrayOf(tint(0.92f), tint(0.84f)), 20, tint(0.62f))
            else bg(intArrayOf(Color.WHITE, tint(0.93f)), 20, tint(0.62f))
            setPadding(dp(10), dp(14), dp(10), dp(14))
            clipChildren = false; clipToPadding = false
        }
        fun softBg(accent: Int): Int {
            fun mix(v: Int, t: Int, f: Float) = (v + (t - v) * f).toInt()
            return if (darkMode) Color.rgb(
                mix(Color.red(accent), 10, 0.72f),
                mix(Color.green(accent), 18, 0.72f),
                mix(Color.blue(accent), 28, 0.72f))
            else Color.rgb(
                mix(Color.red(accent), 255, 0.86f),
                mix(Color.green(accent), 255, 0.86f),
                mix(Color.blue(accent), 255, 0.86f))
        }
        fun segment(count: Int, label: String, iconRes: Int, accent: Int) {
            val seg = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
            seg.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(softBg(accent)) }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    .apply { gravity = Gravity.CENTER_HORIZONTAL }
                addView(icon(iconRes, 22, accent).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        dp(22), dp(22), Gravity.CENTER) })
            })
            seg.addView(textRaw("$count", 24, true, navy, Gravity.CENTER).apply {
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(6) }
            })
            seg.addView(text(label, 12, true, navy, Gravity.CENTER).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            summary.addView(seg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        fun summaryDivider() = View(this).apply {
            setBackgroundColor(line)
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(76))
                .apply { gravity = Gravity.CENTER_VERTICAL }
        }
        segment(accs.size, "Akun", R.drawable.ic_person, blue)
        summary.addView(summaryDivider())
        segment(accs.count { statusOf(it) == "Aktif" }, "Aktif",
            R.drawable.ic_check, green)
        summary.addView(summaryDivider())
        segment(accs.count { statusOf(it) == "Mati" }, "Mati",
            R.drawable.ic_close, red)
        summary.addView(summaryDivider())
        segment(accs.count { statusOf(it) == "Tidur" }, "Tidur",
            R.drawable.ic_moon, greyPill)
        add(content, summary)
        content.addView(searchField("Cari akun...", query) { q ->
            query = q; renderAccountsList()
        })
        val filters = row()
        // Fixed design labels (Status/Label/Urutkan) so the text
        // never truncates; the active choice is checked inside
        // each dropdown panel. Unequal weights give "Urutkan"
        // the room its 16sp text + 20dp chevron needs.
        filters.addView(dropdown("Status",
            listOf("Semua", "Aktif", "Tidur",
                "Mati"), statusFilter) {
            statusFilter = it; render()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f).apply { rightMargin = dp(6) })
        filters.addView(dropdown("Label",
            listOf("Semua label") + LabelStore.all(this), labelFilter,
            rawOptions = true) {
            labelFilter = it; render()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f).apply { rightMargin = dp(6) })
        filters.addView(dropdown("Urutkan",
            listOf("Nama", "Token", "Reset", "Perhatian"), sortMode) {
            sortMode = it; render()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f).apply { rightMargin = dp(6) })
        filters.addView(exactHeightFrame(appButtonHeightPx(52)).apply {
            background = if (multiSelect) bg(intArrayOf(blue, blue), 12) else bg(intArrayOf(tint(0.94f), tint(0.80f)), 12, tint(0.62f))
            layoutParams = LinearLayout.LayoutParams(
                dp(44), ViewGroup.LayoutParams.WRAP_CONTENT)
            isClickable = true
            setOnClickListener {
                multiSelect = !multiSelect
                if (!multiSelect) selectedSlots.clear()
                render()
            }
            describe(this, "Pilih banyak akun")
            addView(icon(R.drawable.ic_multi_select, 20,
                if (multiSelect) Color.WHITE else blue).apply {
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER) })
        })
        add(content, filters, 8)
        val box = col(); accountsListBox = box; add(content, box)
        renderAccountsList()
    }
    private fun renderAccountsList() {
        val box = accountsListBox ?: return
        box.removeAllViews()
        val accs = displayAccounts()
        if (multiSelect) {
            val bar = col().apply {
                background = cardBg(); setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            bar.addView(text("${selectedSlots.size} akun dipilih", 16, true))
            val actions = row()
            fun act(label: String, danger: Boolean = false, click: () -> Unit) {
                actions.addView(appButton(label, danger = danger,
                    heightDp = 56, textSp = 12, radiusDp = 14,
                    click = click),
                    LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { rightMargin = dp(6) })
            }
            act("Sematkan") {
                selectedSlots.forEach { s ->
                    AccountMetaStore.update(this, s) { it.copy(pinned = true) } }
                toast("${selectedSlots.size} akun disematkan"); render()
            }
            act("Tidurkan") {
                selectedSlots.forEach { s ->
                    AccountMetaStore.update(this, s) { it.copy(sleeping = true) } }
                toast("${selectedSlots.size} akun ditidurkan"); render()
            }
            act("Hapus", true) {
                if (selectedSlots.isEmpty()) { toast("Belum ada akun dipilih"); return@act }
                confirmDialog("Hapus akun",
                    "${selectedSlots.size} akun dan sesinya dihapus dari perangkat.", "Hapus", true) {
                    selectedSlots.toList().forEach { s ->
                        accounts().firstOrNull { it.slot == s }
                            ?.let { clearAccountIdentity(it) }
                        AccountStore.remove(this, s); AccountMetaStore.remove(this, s) }
                    selectedSlots.clear(); multiSelect = false; render()
                }
            }
            act("Batal") { multiSelect = false; selectedSlots.clear(); render() }
            bar.addView(actions)
            box.addView(bar, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        }
        var shown = accs.filter {
            (query.isBlank() || displayName(it).contains(query, true) ||
                emailOf(it).contains(query, true)) &&
            (statusFilter == "Semua" || statusOf(it) == statusFilter) &&
            (labelFilter == "Semua label" || it.meta.label == labelFilter)
        }
        shown = when (sortMode) {
            "Token" -> shown.sortedByDescending { tokenValue(it.meta.tokensLeft) ?: -1.0 }
            "Reset" -> shown.sortedWith(compareBy<Acc> { resetCalendar(it) == null }
                .thenBy { resetCalendar(it)?.timeInMillis ?: Long.MAX_VALUE })
            "Perhatian" -> shown.sortedBy { if (statusOf(it) == "Mati") 0 else 1 }
            else -> shown.sortedBy { displayName(it).lowercase() }
        }
        if (shown.isEmpty()) {
            spacer(box, 8)
            val c = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
                gravity = Gravity.CENTER_HORIZONTAL
            }
            c.addView(icon(R.drawable.ic_person, 24, blue)); spacer(c, 10)
            if (accs.isEmpty()) {
                c.addView(text("Belum ada akun", 16, true, navy, Gravity.CENTER))
                c.addView(text("Tambah akun atau impor cadangan", 12, false, muted, Gravity.CENTER))
            } else {
                // Filter empty is not "no accounts": total exists.
                c.addView(text("Tidak ada akun yang cocok", 16, true, navy, Gravity.CENTER))
                c.addView(text("${accs.size} akun tersimpan, ubah filter atau pencarian",
                    12, false, muted, Gravity.CENTER))
                c.addView(appButton("Reset filter", filled = true,
                    heightDp = 48, radiusDp = 24) {
                    query = ""; statusFilter = "Semua"
                    labelFilter = "Semua label"; render()
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(10) })
            }
            box.addView(c); return
        }
        val groups = listOf(
            Triple("Disematkan", R.drawable.ic_pin, shown.filter { it.meta.pinned }),
            Triple("Aktif", R.drawable.ic_status_dot,
                shown.filter { !it.meta.pinned && statusOf(it) == "Aktif" }),
            Triple("Tidur", R.drawable.ic_moon,
                shown.filter { !it.meta.pinned && statusOf(it) == "Tidur" }),
            Triple("Mati", R.drawable.ic_alert,
                shown.filter { !it.meta.pinned && statusOf(it) == "Mati" }))
        for ((name, iconRes, list) in groups) if (list.isNotEmpty()) {
            val groupCard = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            val collapsed = collapsedGroups.contains(name)
            sectionHeader(groupCard, iconRes, "$name (${list.size})",
                chevron = true, collapsed = collapsed,
                iconTint = if (name == "Aktif") green else blue) {
                if (collapsed) collapsedGroups.remove(name) else collapsedGroups.add(name)
                renderAccountsList()
            }
            if (!collapsed) list.forEachIndexed { i, a ->
                if (i > 0) dividerH(groupCard)
                groupCard.addView(accountRowView(a))
            }
            box.addView(groupCard, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        }
    }
    /** Bottom sheet panel per design 03. */
    private fun accountPanel(a: Acc) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = col().apply {
            background = bg(intArrayOf(tint(0.95f), tint(0.80f)), 24, line)
            // Design 20dp plus the navigation-bar inset,
            // once, so the last button row clears the bar.
            setPadding(dp(20), dp(10), dp(20), dp(20) + navBarBottomPx)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        panel.addView(View(this).apply {
            background = bg(intArrayOf(line, line), 3)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(5))
        })
        val closeRow = row()
        closeRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        closeRow.addView(icon(R.drawable.ic_close, 24, navy).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = UiText.tr(this@FinalUiActivity, "Tutup")
            setOnClickListener { dialog.dismiss() }
        })
        panel.addView(closeRow)
        // Build 62: the photo itself opens Ganti foto profil;
        // pagePhoto existed since the design build but no
        // entry point ever reached it.
        panel.addView(avatar(a, 48).apply {
            isClickable = true
            describe(this, "Ganti foto profil")
            setOnClickListener { dialog.dismiss(); go("GantiFoto", a.slot) }
        }); spacer(panel, 10)
        panel.addView(textRaw(displayName(a), 24, true, navy, Gravity.CENTER).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (emailOf(a).contains("@")) panel.addView(
            textRaw(emailOf(a), 16, false, muted, Gravity.CENTER).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val pills = row(Gravity.CENTER)
        pills.addView(statusPill(statusOf(a)))
        a.meta.label?.takeIf { it.isNotBlank() }?.let {
            pills.addView(lightPill(it, raw = true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(8) } })
        }
        if (a.meta.pinned) {
            val pinRow = row(Gravity.CENTER)
            pinRow.addView(icon(R.drawable.ic_pin, 24, blue))
            pinRow.addView(text("Disematkan", 16, true, blue))
            pinRow.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { leftMargin = dp(8) }
            pills.addView(pinRow)
        }
        panel.addView(pills, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) })
        val tokenRow = row(Gravity.CENTER)
        tokenRow.addView(text("Token: ${tokenText(a)}", 16, true))
        tokenRow.addView(dividerV(24))
        tokenRow.addView(text("Reset: ${resetDate(a)}", 16, true))
        panel.addView(tokenRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10) })
        val open = appButton("Buka chat",
            iconRes = R.drawable.ic_person_chat, filled = true) {
            dialog.dismiss(); openSession(a)
        }
        panel.addView(open, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        val menuItems = listOf(
            Triple(if (a.meta.pinned) "Lepas sematan" else "Sematkan",
                if (a.meta.pinned) R.drawable.ic_pin_off else R.drawable.ic_pin, false),
            Triple("Kelola label", R.drawable.ic_tag, false),
            Triple(if (a.meta.sleeping) "Bangunkan" else "Tidurkan",
                if (a.meta.sleeping) R.drawable.ic_sun else R.drawable.ic_moon, false),
            Triple("Sinkronkan", R.drawable.ic_refresh, false),
            Triple("Ganti foto", R.drawable.ic_image, false),
            Triple("Login ulang", R.drawable.ic_login, false),
            Triple("Auto approve", R.drawable.ic_shield, false),
            Triple("Edit nama", R.drawable.ic_pencil, false),
            Triple("Edit email", R.drawable.ic_mail, false),
            Triple("Hapus akun", R.drawable.ic_trash, true))
        menuItems.chunked(3).forEach { chunk ->
            val gridRow = row()
            chunk.forEach { (label, iconRes, danger) ->
                val cell = appButton(label, iconRes = iconRes,
                    danger = danger, heightDp = 72, textSp = 12,
                    radiusDp = 14, vertical = true) {
                        dialog.dismiss()
                        when (label) {
                            "Lepas sematan", "Sematkan" -> {
                                AccountMetaStore.update(this@FinalUiActivity, a.slot) {
                                    it.copy(pinned = !it.pinned) }; render() }
                            "Kelola label" -> go("KelolaLabel", a.slot)
                            "Tidurkan", "Bangunkan" -> {
                                AccountMetaStore.update(this@FinalUiActivity, a.slot) {
                                    it.copy(sleeping = !it.sleeping) }; render() }
                            "Sinkronkan" -> syncAll()
                            "Ganti foto" -> go("GantiFoto", a.slot)
                            "Login ulang" -> go("LoginUlang", a.slot)
                            "Auto approve" -> go("AutoApprove", a.slot)
                            "Edit nama" -> editNameDialog(a)
                            "Edit email" -> editEmailDialog(a)
                            "Hapus akun" -> confirmDialog("Hapus akun",
                                "Akun ${displayName(a)} dan sesinya dihapus dari perangkat.",
                                "Hapus", true) {
                                clearAccountIdentity(a)
                                AccountStore.remove(this@FinalUiActivity, a.slot)
                                AccountMetaStore.remove(this@FinalUiActivity, a.slot)
                                AutoApprove.clearAccount(this@FinalUiActivity, a.slot)
                                render()
                            }
                        }
                }
                gridRow.addView(cell, LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = dp(6) })
            }
            // Build 62: pad the short last row (7 items) with
            // invisible cells so the visible cells keep the
            // same column widths as the full rows above.
            repeat(3 - chunk.size) {
                gridRow.addView(View(this),
                    LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { rightMargin = dp(6) })
            }
            panel.addView(gridRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        dialog.setContentView(ScrollView(this).apply {
            clipToPadding = false; addView(panel)
        })
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setGravity(Gravity.BOTTOM)
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    /** Edit nama tampil di app. Nama akun Muse di server
     *  tidak berubah; nama baru ikut tersimpan di backup. */
    private fun editNameDialog(a: Acc) {
        val box = col().apply { setPadding(dp(4), dp(10), dp(4), dp(4)) }
        box.addView(text(displayName(a), 16, true, navy))
        val cur = emailOf(a)
        if (cur.contains("@")) box.addView(textRaw(cur, 12, false, muted))
        val (wrap, field) = editField("Nama baru", displayName(a), false)
        box.addView(wrap)
        appDialog("Edit nama", box, "Simpan") {
            val name = field.text.toString().trim()
            if (name.isBlank()) { toast("Nama tidak boleh kosong"); return@appDialog }
            AccountStore.rename(this, a.slot, name)
            toast("Nama disimpan")
            render()
        }
    }
    /** Edit catatan email di app saja. Email akun Meta
     *  tidak berubah dari sini. */
    private fun editEmailDialog(a: Acc) {
        val box = col().apply { setPadding(dp(4), dp(10), dp(4), dp(4)) }
        box.addView(text(displayName(a), 16, true, navy))
        val cur = emailOf(a)
        if (cur.contains("@")) box.addView(textRaw(cur, 12, false, muted))
        val (wrap, field) = editField("Email baru", cur, true)
        box.addView(wrap)
        appDialog("Edit email", box, "Simpan") {
            val mail = RefreshLogic.cleanEmail(field.text.toString())
            if (mail == null) { toast("Email tidak valid"); return@appDialog }
            setPrefS("email_${a.slot}", mail)
            AccountMetaStore.update(this, a.slot) {
                it.copy(email = mail, emailReadAt = System.currentTimeMillis())
            }
            toast("Email disimpan")
            render()
        }
    }
    private fun editField(label: String, value: String,
                          email: Boolean): Pair<LinearLayout, EditText> {
        val wrap = col().apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        wrap.addView(text(label, 12, false, muted))
        val field = EditText(this).apply {
            setText(value); setSelection(text.length)
            textSize = 16f * SettingsPrefs.textScale(this@FinalUiActivity)
            setTextColor(navy); setHintTextColor(muted)
            typeface = Fonts.regular(this@FinalUiActivity)
            background = bg(intArrayOf(tint(0.97f), tint(0.97f)), 14, line)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or
                if (email) InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                else InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        }
        wrap.addView(field)
        return wrap to field
    }
    /** Auto approve per akun: default mati, nyala pertama
     *  wajib peringatan, trust hanya site exact-host untuk
     *  buka situs/unduh. Kelas manual terkunci tidak ada
     *  tombol trust. Pending + log lokal teredaksi. */
    private fun pageAutoApprove(slot: String) {
        title("Auto approve")
        val cfg = AutoApprove.config(this, slot)
        val en = UiText.english(this)
        val card = col().apply {
            background = cardBg()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val head = row(Gravity.CENTER)
        head.addView(icon(R.drawable.ic_shield, 24, blue))
        head.addView(text("Auto approve", 16, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8) } })
        head.addView(switchView(cfg.enabled, "Auto approve") { on ->
            if (on && !cfg.warned) {
                confirmDialog("Auto approve",
                    if (en) "This clicks Allow only for sites you explicitly trust, for opening a site or downloading. Money, password, OTP, upload, post, send, connector, device and destructive cards always stay manual. Turn on for this account?"
                    else "Ini hanya mengklik Izinkan untuk situs yang kamu percaya secara eksplisit, untuk membuka situs atau mengunduh. Kartu uang, kata sandi, OTP, unggah, posting, kirim, konektor, perangkat, dan destruktif selalu manual. Nyalakan untuk akun ini?",
                    if (en) "Turn on" else "Nyalakan") {
                    AutoApprove.saveConfig(this, slot,
                        cfg.copy(enabled = true, warned = true))
                    render()
                }
                render()
            } else {
                AutoApprove.saveConfig(this, slot,
                    cfg.copy(enabled = on, warned = true))
                render()
            }
        })
        card.addView(head)
        card.addView(text(
            if (en) "Off by default for this account. Unknown cards wait here and are never clicked."
            else "Mati secara bawaan untuk akun ini. Kartu tak dikenal menunggu di sini dan tidak pernah diklik.",
            12, false, muted).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) } })
        add(content, card)
        spacer(content, 14)
        add(content, text(
            if (en) "Sensitive categories" else "Kategori sensitif",
            16, true))
        add(content, text(
            if (en) "Locked by default for this account. Opening one still needs a trusted site."
            else "Terkunci secara bawaan untuk akun ini. Membuka satu kategori tetap butuh situs tepercaya.",
            12, false, muted), 6)
        val catLabels = mapOf(
            "money" to ("Uang / checkout" to "Money / checkout"),
            "password" to ("Kata sandi" to "Password"),
            "otp" to ("OTP" to "OTP"),
            "pin" to ("PIN" to "PIN"),
            "credential" to ("Kredensial" to "Credential"),
            "upload" to ("Unggah publik" to "Public upload"),
            "post-send" to ("Posting / kirim" to "Post / send"),
            "connector" to ("Konektor" to "Connector"),
            "device" to ("Perangkat" to "Device"),
            "destructive" to ("Destruktif" to "Destructive"),
            "inter-agent" to ("Antaragen" to "Inter-agent"))
        AutoApprove.SENSITIVE_CATEGORIES.forEach { cat ->
            val label = catLabels[cat]?.let {
                if (en) it.second else it.first } ?: cat
            val r = row(Gravity.CENTER).apply {
                background = cardBg()
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
            r.addView(icon(R.drawable.ic_lock, 24, blue))
            r.addView(text(label, 16, true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(8) } })
            r.addView(switchView(
                cat in cfg.unlockedCategories, label) { on ->
                val now = AutoApprove.config(this, slot)
                if (on && cat !in now.warnedCategories) {
                    confirmDialog(label,
                        if (en) "Open this sensitive category for this account only? Cards still need a trusted site."
                        else "Buka kategori sensitif ini hanya untuk akun ini? Kartu tetap butuh situs tepercaya.",
                        if (en) "Open" else "Buka") {
                        AutoApprove.saveConfig(this, slot, now.copy(
                            unlockedCategories =
                                (now.unlockedCategories + cat)
                                    .distinct(),
                            warnedCategories =
                                (now.warnedCategories + cat)
                                    .distinct()))
                        render()
                    }
                    render()
                } else {
                    AutoApprove.saveConfig(this, slot, now.copy(
                        unlockedCategories = if (on)
                            (now.unlockedCategories + cat).distinct()
                        else now.unlockedCategories - cat,
                        warnedCategories =
                            (now.warnedCategories + cat).distinct()))
                    render()
                }
            })
            add(content, r, 8)
        }
        val pending = AutoApprove.pending(this, slot)
        if (pending.isNotEmpty()) {
            spacer(content, 14)
            add(content, text(
                if (en) "Waiting" else "Menunggu", 16, true))
            pending.forEach { p ->
                val pc = col().apply {
                    background = cardBg()
                    setPadding(dp(16), dp(12), dp(16), dp(12))
                }
                pc.addView(text(
                    if (p.locked) (if (en) "Manual only" else "Manual saja")
                    else p.site.ifBlank { p.category },
                    16, true))
                pc.addView(text(p.summary.take(240), 12, false,
                    muted).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(6) } })
                if (!p.locked && p.site.isNotBlank() &&
                    (p.category == "open-site" ||
                        p.category == "download")) {
                    pc.addView(appButton(
                        if (en) "Trust this site" else "Percaya situs ini",
                        iconRes = R.drawable.ic_shield) {
                        val now = AutoApprove.config(this, slot)
                        AutoApprove.saveConfig(this, slot, now.copy(
                            trustedSites = (now.trustedSites +
                                p.site).distinct()
                                .take(AutoApprove.MAX_TRUST)))
                        AutoApprove.removePending(this, slot,
                            p.fingerprint)
                        render()
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT)
                            .apply { topMargin = dp(10) } })
                }
                add(content, pc, 8)
            }
        }
        if (cfg.trustedSites.isNotEmpty()) {
            spacer(content, 14)
            add(content, text(
                if (en) "Trusted sites" else "Situs tepercaya",
                16, true))
            cfg.trustedSites.forEach { site ->
                val r = row(Gravity.CENTER).apply {
                    background = cardBg()
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                }
                r.addView(textRaw(site, 16, true, navy).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
                r.addView(appButton(
                    if (en) "Remove" else "Cabut",
                    heightDp = 44, textSp = 12) {
                    val now = AutoApprove.config(this, slot)
                    AutoApprove.saveConfig(this, slot, now.copy(
                        trustedSites = now.trustedSites - site))
                    render()
                })
                add(content, r, 8)
            }
        }
        val logs = AutoApprove.logs(this, slot)
        if (logs.isNotEmpty()) {
            spacer(content, 14)
            add(content, text(
                if (en) "History" else "Riwayat", 16, true))
            logs.takeLast(20).reversed().forEach {
                add(content, text(it, 12, false, muted), 6)
            }
        }
    }
    private fun pageAddAccount() {
        title("Tambah akun")
        menuCard(R.drawable.ic_person_plus, "Masuk akun Muse baru", chevron = false) {
            addAccountDialog() }
        primary("Tambah akun", iconRes = R.drawable.ic_plus) { addAccountDialog() }
        menuCard(R.drawable.ic_download, "Impor dari cadangan", chevron = false) {
            importPicker.launch(arrayOf("*/*")) }
    }
    private fun addAccountDialog() {
        val box = col().apply { setPadding(dp(20), dp(10), dp(20), dp(10)) }
        val name = input("Nama akun")
        box.addView(name)
        appDialog("Tambah akun", box, "Tambah") {
                val slot = AccountStore.add(this, name.text.toString().ifBlank { "Akun Muse" })
                if (slot == null) toast("Batas 1000 akun tercapai")
                else {
                    try { UnreadScheduler.scheduleAll(this) } catch (_: Exception) {}
                    // Email comes only from the WebView login
                    // input and is saved after login proof.
                    // Refresh after proof targets this slot only.
                    tab = "Dashboard"; stack.clear()
                    val a = accounts().first { it.slot == slot }
                    openSession(a, MuseSessionActivity.LOGIN_KIND_ADD)
                }
            }
    }
    private fun pageResetSchedule() {
        title("Jadwal reset kuota")
        val accs = accounts().sortedWith(
            compareBy<Acc> { resetCalendar(it) == null }
                .thenBy { resetCalendar(it)?.timeInMillis ?: Long.MAX_VALUE })
        if (accs.isEmpty()) { emptyState("Belum ada akun", iconRes = R.drawable.ic_calendar); return }
        val c = card()
        // Build 87: the same account row as Akun/Dashboard.
        // The old one-line row locked avatar+pill+token+
        // divider+reset to fixed widths and left about 37dp
        // for the name at 360dp.
        accs.forEachIndexed { i, a ->
            if (i > 0) dividerH(c)
            c.addView(accountRowView(a))
        }
    }
    private fun accountHeadCard(a: Acc): LinearLayout {
        val head = card(); val r = row(); r.addView(avatar(a, 48))
        val t = col().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
        }
        t.addView(textRaw(displayName(a), 16, true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (emailOf(a).contains("@")) t.addView(
            textRaw(emailOf(a), 12, false, muted).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        r.addView(t)
        r.addView(statusPill(statusOf(a)))
        head.addView(r)
        return head
    }
    private fun pageLabels(slot: String) {
        title("Kelola label")
        val a = accounts().firstOrNull { it.slot == slot } ?: return
        accountHeadCard(a)
        val labels = (listOf("Utama", "Kerja", "Cadangan", "Pribadi") +
            LabelStore.all(this)).distinct()
        if (labelTempSlot != slot) { labelTempSlot = slot; labelTempValue = a.meta.label ?: "" }
        val list = card(content, 8)
        // One label per account: single-select checkboxes,
        // tapping the chosen label again clears it.
        labels.forEach { label ->
            checkRow(list, label, iconRes = R.drawable.ic_tag,
                value = labelTempValue == label, rawLabel = true) { v ->
                labelTempValue = if (v) label else ""
                render()
            }
        }
        val newLabel = input("Tambah label baru"); content.addView(newLabel)
        primary("Simpan", iconRes = R.drawable.ic_save) {
            val finalLabel = newLabel.text.toString().trim()
                .ifBlank { labelTempValue }
            if (finalLabel.isNotBlank()) LabelStore.register(this, finalLabel)
            AccountMetaStore.update(this, slot) {
                it.copy(label = finalLabel.ifBlank { null }) }
            labelTempSlot = ""; labelTempValue = ""
            toast("Label disimpan"); back()
        }
    }
    private fun pagePhoto(slot: String) {
        title("Ganti foto profil")
        val a = accounts().firstOrNull { it.slot == slot } ?: return
        accountHeadCard(a)
        menuCard(R.drawable.ic_image, "Pilih dari galeri") {
            pendingPhotoSlot = slot; photoPicker.launch("image/*") }
        menuCard(R.drawable.ic_camera, "Ambil foto") {
            pendingPhotoSlot = slot; cameraPicker.launch(null) }
        secondary("Hapus foto profil", 8, true, R.drawable.ic_trash) {
            confirmDialog("Hapus foto profil",
                "Foto profil ${displayName(a)} dihapus dari perangkat.", "Hapus", true) {
                AccountPhotos.delete(this, slot); toast("Foto profil dihapus"); render()
            }
        }
    }
    private fun pageRelogin(slot: String) {
        title("Login ulang")
        val a = accounts().firstOrNull { it.slot == slot } ?: return
        accountHeadCard(a)
        val c = card(content, 8)
        c.addView(text(if (statusOf(a) == "Mati")
            "Sesi akun ini berakhir. Login lagi melalui halaman Muse resmi."
            else "Akun ini berstatus ${statusOf(a)}. Login ulang membuka halaman Muse resmi.",
            16, false, navy))
        primary("Login ulang", iconRes = R.drawable.ic_login) {
            openSession(a, MuseSessionActivity.LOGIN_KIND_RELOGIN)
        }
    }
    private fun categoryIcon(category: String): Int = when (category) {
        "Mati" -> R.drawable.ic_login
        "Kuota habis" -> R.drawable.ic_database
        "Reset kuota" -> R.drawable.ic_refresh
        "Pesan baru" -> R.drawable.ic_faq
        "Sinkronisasi gagal" -> R.drawable.ic_warn
        "Pengingat cadangan" -> R.drawable.ic_download
        "Pemeriksaan gagal" -> R.drawable.ic_alert
        else -> R.drawable.ic_bell
    }
    private fun pageNotifications() {
        title("Notifikasi")
        val items = NewUiStore.list(this, "final_notifications")
        if (items.isEmpty()) { emptyState("Belum ada notifikasi"); return }
        secondary("Tandai semua dibaca", 0, iconRes = R.drawable.ic_mail_open) {
            val updated = items.map { JSONObject(it.toString()).put("read", true) }
            NewUiStore.replace(this, "final_notifications", updated); render()
        }
        items.forEach { item ->
            val c = card(content, 8); val r = row()
            r.addView(icon(categoryIcon(item.optString("category")), 24, blue))
            r.addView(dividerV())
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            t.addView(text(item.optString("category"), 16, true))
            val detail = listOf(item.optString("account"), item.optString("detail"))
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.isNotBlank()) t.addView(text(detail, 12, false, muted))
            r.addView(t)
            val timeCol = col().apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(12) }
            }
            timeCol.addView(text(formatTime(item.optLong("at")), 12, false, muted, Gravity.END))
            if (!item.optBoolean("read")) timeCol.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(red) }
                layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { topMargin = dp(6) }
            })
            r.addView(timeCol)
            c.addView(r)
            c.isClickable = true
            c.setOnClickListener {
                // Build 73 perintah user 24 Des 04:07 WIB:
                // klik notif titik merahnya hilang DAN
                // diarahkan ke halaman berkaitan, bukan cuma
                // hilang. Cadangan masuk halaman Cadangan,
                // notif akun langsung membuka chat akun itu.
                val updated = items.map {
                    if (it.optLong("at") == item.optLong("at") &&
                        it.optString("category") == item.optString("category"))
                        JSONObject(it.toString()).put("read", true) else it
                }
                NewUiStore.replace(this, "final_notifications", updated)
                val category = item.optString("category")
                val accountName = item.optString("account")
                when {
                    category == "Pengingat cadangan" -> {
                        tab = "Cadangan"; stack.clear(); render()
                    }
                    accountName.isNotBlank() -> {
                        val acc = accounts().firstOrNull {
                            it.name == accountName ||
                                displayName(it) == accountName
                        } ?: accounts().firstOrNull {
                            it.name.startsWith(accountName) ||
                                accountName.startsWith(displayName(it))
                        }
                        if (acc != null) {
                            renderNav()
                            openSession(acc)
                        } else {
                            toast("Akun tidak ditemukan")
                            render()
                        }
                    }
                    else -> render()
                }
            }
        }
    }

    // ---------- Cadangan ----------
    private fun backupDir(): File = File(filesDir, "backups").apply { mkdirs() }
    private fun exportChoices(): List<Triple<String, String, Int>> = listOf(
        Triple("akun", "Akun", R.drawable.ic_person),
        Triple("label", "Label", R.drawable.ic_tag),
        Triple("foto", "Foto profil", R.drawable.ic_image),
        Triple("pengaturan", "Pengaturan aplikasi", R.drawable.ic_gear))
    private fun pageBackupHome() {
        title("Cadangan", false)
        // One inline page: contents, password, export, import,
        // file management and last result, per design 04.
        val export = card()
        sectionHeader(export, R.drawable.ic_upload, "Ekspor cadangan")
        spacer(export, 6)
        exportChoices().forEach { (key, label, iconRes) ->
            checkRow(export, label, iconRes = iconRes, value = prefs("export_$key", true)) {
                setPref("export_$key", it)
            }
        }
        checkRow(export, "Sertakan sesi", "Impor langsung hidup",
            iconRes = R.drawable.ic_shield, value = backupIncludeSessions) {
            backupIncludeSessions = it
            if (it) backupUsePassword = true
            render()
        }
        dividerH(export)
        toggleRow(export, "Pakai password", iconRes = R.drawable.ic_lock,
            value = backupUsePassword) {
            if (backupIncludeSessions && !it) {
                toast("Cadangan berisi sesi wajib berpassword")
            } else {
                backupUsePassword = it; render()
            }
        }
        var passField: EditText? = null; var confirmField: EditText? = null
        if (backupUsePassword) {
            val (wrap1, f1) = passwordField("Password cadangan", backupPassword)
            val (wrap2, f2) = passwordField("Konfirmasi password", backupPassword)
            content.addView(wrap1); content.addView(wrap2)
            passField = f1; confirmField = f2
        }
        primary("Buat cadangan", iconRes = R.drawable.ic_database) {
            if (backupUsePassword &&
                    (!BackupJson.passwordAcceptable(
                        passField?.text.toString()) ||
                    passField?.text.toString() != confirmField?.text.toString())) {
                toast("Password tidak sama atau minimal 8 karakter")
                return@primary
            }
            backupPassword = if (backupUsePassword) passField?.text.toString() else ""
            val name = "MuseSpace_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.json"
            exportPicker.launch(name)
        }
        menuCard(R.drawable.ic_download, "Impor cadangan", "Pilih file cadangan") {
            importPicker.launch(arrayOf("*/*")) }
        menuCard(R.drawable.ic_file, "Kelola file cadangan",
            "Cari, urutkan, impor, bagikan, ganti nama, hapus") { go("KelolaFile") }
        val c = card(content, 8)
        sectionHeader(c, R.drawable.ic_history, "Hasil terakhir")
        spacer(c, 6)
        lastResultRows(c)
    }
    private fun pageExportChoice() {
        title("Pilih isi ekspor")
        val c = card()
        exportChoices().forEach { (key, label, iconRes) ->
            checkRow(c, label, iconRes = iconRes, value = prefs("export_$key", true)) {
                setPref("export_$key", it)
            }
        }
        checkRow(c, "Sertakan sesi", "Impor langsung hidup",
            iconRes = R.drawable.ic_shield, value = backupIncludeSessions) {
            backupIncludeSessions = it
            if (it) backupUsePassword = true
            render()
        }
        primary("Lanjut", iconRes = R.drawable.ic_chev) { go("PasswordCadangan") }
    }
    private fun pageBackupPassword() {
        title("Password cadangan")
        val c = card()
        toggleRow(c, "Pakai password", iconRes = R.drawable.ic_lock,
            value = backupUsePassword) {
            if (backupIncludeSessions && !it) {
                toast("Cadangan berisi sesi wajib berpassword")
            } else {
                backupUsePassword = it; render()
            }
        }
        var passField: EditText? = null; var confirmField: EditText? = null
        if (backupUsePassword) {
            val (wrap1, f1) = passwordField("Password cadangan", backupPassword)
            val (wrap2, f2) = passwordField("Konfirmasi password", backupPassword)
            content.addView(wrap1); content.addView(wrap2)
            passField = f1; confirmField = f2
        }
        primary("Buat cadangan", iconRes = R.drawable.ic_database) {
            if (backupUsePassword &&
                    (!BackupJson.passwordAcceptable(
                        passField?.text.toString()) ||
                    passField?.text.toString() != confirmField?.text.toString())) {
                toast("Password tidak sama atau minimal 8 karakter")
                return@primary
            }
            backupPassword = if (backupUsePassword) passField?.text.toString() else ""
            val name = "MuseSpace_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.json"
            exportPicker.launch(name)
        }
    }
    /** Stored contents ("Akun, Label, ...") shown with each
     *  part translated, so English never shows the raw
     *  Indonesian join and Indonesian stays as stored. */
    private fun backupContentsDisplay(raw: String): String =
        raw.split(", ").joinToString(", ") { UiText.tr(this, it) }
    private fun backupContentsLabel(): String {
        val parts = exportChoices()
            .filter { prefs("export_${it.first}", true) }
            .map { it.second }.toMutableList()
        if (backupIncludeSessions) parts.add("Sesi")
        return parts.joinToString(", ").ifBlank { "Kosong" }
    }
    private fun backupJson(): String {
        val root = JSONObject(BackupJson.build(this))
        if (!prefs("export_akun", true)) {
            // Settings-only export: photos keyed by slot
            // would be orphans without their accounts.
            root.put("accounts", JSONArray())
            root.put("photos", JSONObject())
        }
        if (!prefs("export_foto", true)) root.put("photos", JSONObject())
        if (!prefs("export_label", true)) {
            val arr = root.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until arr.length())
                arr.optJSONObject(i)?.optJSONObject("meta")?.remove("label")
        }
        if (prefs("export_pengaturan", true)) {
            // Typed values: booleans stay booleans (build 53
            // read them as strings and crashed with ClassCast).
            val settings = JSONObject()
            // Whitelist export (build 87): PIN/recovery,
            // notification rows, emails and device state
            // never leave the phone in a backup.
            NewUiStore.typedAllForExport(this).forEach { (key, value) ->
                settings.put(key, when (value) {
                    is Boolean -> JSONObject().put("t", "b").put("v", value)
                    is Int -> JSONObject().put("t", "i").put("v", value)
                    is Long -> JSONObject().put("t", "l").put("v", value)
                    is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", value)
                    else -> return@forEach
                })
            }
            root.put("settings", settings)
        }
        root.put("format", "musespace-1.6.0")
        root.put("exportedAt", System.currentTimeMillis())
        root.put("contents", backupContentsLabel())
        return root.toString(2)
    }
    private fun writeBackup(uri: Uri) {
        if (backupIncludeSessions) {
            // Sessions are collected from each account
            // process first; the combined file is always
            // encrypted with the backup password, cookie
            // plaintext never reaches the export file.
            toast("Mengumpulkan sesi...")
            thread {
                val (sessions, _, _) = try {
                    SessionBackup.collectSessions(
                        this, AtomicBoolean(false)) { _, _, _ -> }
                } catch (_: Exception) {
                    Triple(emptyList(), emptyList(), emptyList())
                }
                runOnUiThread {
                    if (sessions.isEmpty()) {
                        lastBackupResult = JSONObject().put("ok", false)
                            .put("at", System.currentTimeMillis())
                            .put("reason", "Tidak ada sesi yang bisa diekspor")
                            .toString()
                        recordLastResult("Gagal", listOf(
                            Triple("Alasan",
                                "Tidak ada sesi yang bisa diekspor", "red")))
                        stack.clear(); tab = "Cadangan"; go("HasilCadangan")
                    } else {
                        val root = JSONObject(backupJson())
                        root.put("sessions",
                            SessionBackup.sessionsJson(sessions))
                        writeBackupText(uri, SessionCrypto.encrypt(
                            backupPassword,
                            root.toString(2).toByteArray(Charsets.UTF_8)),
                            true)
                    }
                }
            }
            return
        }
        val plain = backupJson()
        val text = if (backupUsePassword)
            SessionCrypto.encrypt(backupPassword, plain.toByteArray(Charsets.UTF_8))
            else plain
        writeBackupText(uri, text, backupUsePassword)
    }
    private fun writeBackupText(uri: Uri, text: String, withPassword: Boolean) {
        val now = System.currentTimeMillis()
        try {
            contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("File tidak bisa ditulis")
            val localName = "MuseSpace_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))}.json"
            val local = File(backupDir(), localName)
            local.writeText(text)
            setPrefS("backup_meta_$localName", JSONObject()
                .put("origin", "Ekspor").put("contents", backupContentsLabel())
                .put("password", withPassword).put("at", now).toString())
            lastBackupResult = JSONObject().put("ok", true).put("name", localName)
                .put("at", now).put("size", local.length())
                .put("contents", backupContentsLabel())
                .put("password", withPassword).toString()
            setPrefS("last_backup",
                "Berhasil · $localName · ${formatTime(now)} · ${formatSize(local.length())}")
            recordLastResult("Cadangan berhasil", listOf(
                Triple("Nama file", localName, "blue"),
                Triple("Ukuran", formatSize(local.length()), "green")), now)
            notifyEvent("Pengingat cadangan", "", "Cadangan berhasil dibuat")
        } catch (e: Exception) {
            val reason = when (e) {
                is SecurityException -> "Izin penyimpanan ditolak"
                else -> e.message?.takeIf { it.isNotBlank() }
                    ?: "Penyimpanan tidak bisa ditulis"
            }
            lastBackupResult = JSONObject().put("ok", false)
                .put("at", now).put("reason", reason).toString()
            setPrefS("last_backup", "Gagal · $reason · ${formatTime(now)}")
            recordLastResult("Gagal", listOf(
                Triple("Alasan", reason, "red")), now)
        }
        stack.clear(); tab = "Cadangan"; go("HasilCadangan")
    }
    private fun pageBackupResult() {
        title("Hasil cadangan")
        val o = try { JSONObject(lastBackupResult) } catch (_: Exception) { JSONObject() }
        if (o.optBoolean("ok")) {
            val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
            c.addView(icon(R.drawable.ic_badge_star, 24, green)); spacer(c, 10)
            c.addView(text("Cadangan berhasil", 24, true, navy, Gravity.CENTER))
            spacer(c, 8)
            c.addView(textRaw(o.optString("name"), 16, true, navy, Gravity.CENTER).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            c.addView(text("${formatTime(o.optLong("at"))} · ${formatSize(o.optLong("size"))}",
                12, false, muted, Gravity.CENTER))
            spacer(c, 8)
            val pills = row(Gravity.CENTER)
            pills.addView(pill(if (o.optBoolean("password")) "Berpassword"
                else "Tanpa password", blue))
            pills.addView(lightPill(
                backupContentsDisplay(o.optString("contents")), raw = true).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(8) } })
            c.addView(pills)
            secondary("Bagikan", 14, iconRes = R.drawable.ic_share) {
                shareBackup(o.optString("name")) }
            primary("Selesai", 8, iconRes = R.drawable.ic_badge_star) { stack.clear(); render() }
        } else {
            val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
            c.addView(icon(R.drawable.ic_warn, 24, red)); spacer(c, 10)
            c.addView(text("Cadangan gagal", 24, true, navy, Gravity.CENTER))
            spacer(c, 8)
            c.addView(text(o.optString("reason").ifBlank { "Penyebab belum diketahui" },
                16, false, navy, Gravity.CENTER))
            c.addView(text(formatTime(o.optLong("at")), 12, false, muted, Gravity.CENTER))
            primary("Coba lagi", 14, iconRes = R.drawable.ic_refresh) {
                stack.clear(); tab = "Cadangan"; render() }
            secondary("Selesai", 8) { stack.clear(); render() }
        }
    }
    private fun shareBackup(name: String) =
        shareBackupFile(File(backupDir(), name))

    private fun shareBackupFile(file: File) {
        // Legacy autobackup lives outside the FileProvider
        // root; share the copy shareableLegacyFile makes in
        // backups/ instead (build 87).
        val shareable = if (file.parentFile?.name == "autobackup")
            AutoBackup.shareableLegacyFile(this) else file
        if (shareable == null || !shareable.exists()) {
            toast("File tidak ditemukan"); return
        }
        val file = shareable
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/json"; putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, UiText.tr(this, "Bagikan cadangan")))
    }
    private fun backupFiles(): List<File> {
        val internal = backupDir().listFiles()?.filter { it.isFile } ?: emptyList()
        val legacyAuto = File(File(filesDir, "autobackup"), AutoBackup.FILE_NAME)
        val all = if (legacyAuto.exists()) internal + legacyAuto else internal
        val filtered = all.filter {
            backupQuery.isBlank() || it.name.contains(backupQuery, true)
        }
        return when (backupSort) {
            "Terlama" -> filtered.sortedBy { it.lastModified() }
            "Nama" -> filtered.sortedBy { it.name.lowercase() }
            "Ukuran" -> filtered.sortedByDescending { it.length() }
            else -> filtered.sortedByDescending { it.lastModified() }
        }
    }
    private fun pageBackupFiles() {
        title("Kelola file cadangan")
        content.addView(searchField("Cari file cadangan", backupQuery) { q ->
            backupQuery = q; renderBackupList()
        })
        val sortRow = row()
        sortRow.addView(dropdown("Urutkan: $backupSort",
            listOf("Terbaru", "Terlama", "Nama", "Ukuran"), backupSort) {
            backupSort = it; render()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        add(content, sortRow, 8)
        val box = col(); backupListBox = box; add(content, box)
        renderBackupList()
    }
    private fun renderBackupList() {
        val box = backupListBox ?: return
        box.removeAllViews()
        val files = backupFiles()
        if (files.isEmpty()) {
            spacer(box, 8)
            val c = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
                gravity = Gravity.CENTER_HORIZONTAL
            }
            c.addView(icon(R.drawable.ic_file, 24, blue)); spacer(c, 10)
            c.addView(text("Belum ada file cadangan", 16, true, navy, Gravity.CENTER))
            box.addView(c); return
        }
        files.forEach { file ->
            val meta = try { JSONObject(prefS("backup_meta_${file.name}")) }
                catch (_: Exception) { JSONObject() }
            val isAuto = file.parentFile?.name == "autobackup" ||
                meta.optString("origin") == "Otomatis"
            // Envelope detection (build 87): plain and
            // encrypted backups both start with "{", so the
            // pill reads the salt/iv/ciphertext fields.
            val hasPassword = if (meta.has("password"))
                meta.optBoolean("password")
            else try {
                file.inputStream().use { input ->
                    BackupJson.readImportTextLimited(input)
                        ?.let { BackupJson.isPasswordProtected(it) }
                        ?: false
                }
            } catch (_: Exception) { false }
            val c = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            c.addView(textRaw(file.name, 16, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.addView(text("${formatTime(file.lastModified())} · ${formatSize(file.length())}",
                12, false, muted))
            val pills = row()
            pills.addView(pill(if (hasPassword) "Berpassword" else "Tanpa password", blue))
            // Backup-origin pill: English "Auto", not the
            // theme word "Automatic".
            pills.addView(lightPill(
                if (isAuto && UiText.english(this)) "Auto"
                else if (isAuto) "Otomatis" else "Ekspor",
                raw = isAuto).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(8) } })
            meta.optString("contents").takeIf { it.isNotBlank() }?.let {
                pills.addView(lightPill(
                    backupContentsDisplay(it), raw = true).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { leftMargin = dp(8) } })
            }
            c.addView(pills, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
            val actions = row()
            listOf(
                Triple("Impor", R.drawable.ic_download, false),
                Triple("Bagikan", R.drawable.ic_share, false),
                Triple("Ganti nama", R.drawable.ic_pencil, false),
                Triple("Hapus", R.drawable.ic_trash, true)
            ).forEach { (label, iconRes, danger) ->
                val cell = col().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = cardBg(); setPadding(dp(4), dp(8), dp(4), dp(8))
                    isClickable = true
                    setOnClickListener {
                        when (label) {
                            "Impor" -> importBackupFile(file)
                            "Bagikan" -> shareBackupFile(file)
                            "Hapus" -> confirmDialog("Hapus file cadangan",
                                "File ${file.name} dihapus dari perangkat.", "Hapus", true) {
                                if (file.delete()) {
                                    NewUiStore.remove(this@FinalUiActivity,
                                        "final_backup_meta_${file.name}")
                                    toast("File cadangan dihapus")
                                } else toast("File tidak bisa dihapus")
                                renderBackupList()
                            }
                            else -> renameBackup(file)
                        }
                    }
                }
                cell.addView(icon(iconRes, 24, if (danger) red else blue))
                cell.addView(text(label, 12, true, if (danger) red else navy, Gravity.CENTER).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                // Minimum 64dp; a wrapped label ("Ganti nama"
                // / "Rename") grows the cell instead of
                // clipping at the bottom.
                actions.addView(cell, LinearLayout.LayoutParams(
                    0, appButtonHeightPx(64), 1f)
                    .apply { rightMargin = dp(6) })
            }
            c.addView(actions)
            box.addView(c, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        }
    }
    private fun renameBackup(file: File) {
        val field = input("Nama file", file.nameWithoutExtension)
        appDialog("Ganti nama", field, "Simpan") {
                val name = field.text.toString().trim()
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                if (name.isNotBlank()) {
                    val target = File(file.parentFile,
                        if (name.endsWith(".json")) name else "$name.json")
                    if (file.renameTo(target)) {
                        val meta = prefS("backup_meta_${file.name}")
                        if (meta.isNotBlank()) setPrefS("backup_meta_${target.name}", meta)
                        toast("Nama file diganti")
                    } else toast("Nama file tidak bisa diganti")
                }
                renderBackupList()
            }
    }
    /**
     * Hasil import (build 68): Hasil terakhir selalu diperbarui
     * bertimestamp WIB, notif hasil tampil sebagai dialog
     * design (bukan toast native hitam saja), dan sesudah
     * import antrean membaca SEMUA akun satu per satu secara
     * nyata dari server tanpa user membuka chat 1/1.
     * Build 67: import berjalan per batch tanpa progres,
     * Hasil terakhir lama tetap tampil seolah tidak terjadi
     * apa-apa, dan antrean auto mengecualikan akun divonis.
     */
    /**
     * Build 71 (opsi 3, nilai di kanan): Hasil terakhir is
     * stored as kind + label/value rows + time and rendered
     * label left, value right, values colored blue/green/red
     * per the mockup. Same information as the old paragraph,
     * nothing dropped, nothing invented. A legacy paragraph
     * string from an older build is split into the same rows
     * so an upgrade never shows the old layout again.
     */
    private fun recordLastResult(kind: String,
                                 rows: List<Triple<String, String, String>>,
                                 at: Long = System.currentTimeMillis()) {
        val arr = JSONArray()
        rows.forEach { (label, value, color) ->
            arr.put(JSONObject().put("label", label)
                .put("value", value).put("color", color))
        }
        setPrefS("last_backup_rows", JSONObject().put("kind", kind)
            .put("at", at).put("rows", arr).toString())
    }
    private fun lastResultRows(c: LinearLayout) {
        var kind = ""; var at = 0L
        val rows = ArrayList<Triple<String, String, String>>()
        val stored = prefS("last_backup_rows")
        if (stored.isNotBlank()) {
            try {
                val o = JSONObject(stored)
                kind = o.optString("kind"); at = o.optLong("at")
                val arr = o.optJSONArray("rows") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    rows.add(Triple(r.optString("label"),
                        r.optString("value"), r.optString("color")))
                }
            } catch (_: Exception) { }
        }
        if (kind.isBlank()) {
            val legacy = prefS("last_backup")
            if (legacy.isBlank()) {
                c.addView(text("Belum ada cadangan", 16, false, navy))
                return
            }
            val parts = legacy.split(" · ")
            kind = parts.first()
            val rest = parts.drop(1).toMutableList()
            if (rest.isNotEmpty() && rest.last().contains("WIB")) {
                rows.add(Triple("Waktu", rest.removeAt(rest.size - 1), "navy"))
            }
            rest.reversed().forEach {
                rows.add(0, Triple("Keterangan", it, "navy"))
            }
        }
        c.addView(text(kind, 16, true, navy))
        rows.forEach { (label, value, color) ->
            val r = row(Gravity.TOP).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) }
            }
            r.addView(text(label, 16, false, muted).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            r.addView(text(value, 16, true, when (color) {
                "green" -> green; "red" -> red; "blue" -> blue
                else -> navy
            }, Gravity.END).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            c.addView(r)
        }
        if (at > 0) {
            val r = row().apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(10) }
            }
            r.addView(text(formatTime(at), 12, false, muted).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            c.addView(r)
        }
    }
    private fun recordImportResult(
        title: String, detail: String, ok: Boolean,
        readAll: Boolean = false,
        rows: List<Triple<String, String, String>>? = null,
        importSlots: List<String> = emptyList(),
    ) {
        // Build 70: sesudah import daftar Akun tampil normal
        // tanpa user reset filter manual. Filter Perlu login
        // yang nempel dari klik kartu status membuat daftar
        // kosong "Tidak ada akun yang cocok" padahal akun
        // tersimpan ada.
        query = ""; statusFilter = "Semua"
        labelFilter = "Semua label"
        setPrefS("last_backup",
            "$title · $detail · ${formatTime(System.currentTimeMillis())}")
        recordLastResult(title, rows ?: listOf(
            Triple("Keterangan", detail, if (ok) "green" else "red")))
        notifyEvent("Pengingat cadangan", "", "$title: $detail")
        toast("$title: $detail")
        // Build 71 perintah user: import berhasil balik ke
        // Dashboard dan loading bacaan tampil di sana, notif
        // hasil tetap tampil sebagai dialog di atasnya.
        // Import gagal, termasuk salah password, tetap di
        // halaman import tempat user berada.
        if (readAll) {
            tab = "Dashboard"; stack.clear()
        }
        render()
        appDialog(title, text(detail +
            if (readAll) "\nMembaca semua akun dari server."
            else "", 16, false, navy).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        }, "Selesai", danger = !ok) { }
        if (readAll) {
            RefreshCoordinator.requestRefresh(
                this, RefreshLogic.Trigger.IMPORT,
                targetSlots = importSlots,
                importSucceeded = true,
            )
            coordinatorSnapshot = RefreshCoordinator.snapshot(this)
            render()
        }
    }
    private fun importBackupFile(file: File) {
        try {
            val text = file.inputStream().use {
                BackupJson.readImportTextLimited(it)
            } ?: throw IllegalStateException("File terlalu besar")
            importText(text)
        } catch (e: Exception) {
            recordImportResult("Gagal impor",
                e.message ?: "File tidak bisa dibaca", ok = false,
                readAll = false)
        }
    }
    private fun importFromUri(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.use {
                BackupJson.readImportTextLimited(it)
            } ?: throw IllegalStateException("File terlalu besar")
            importText(text)
        } catch (e: Exception) {
            recordImportResult("Gagal impor",
                e.message ?: "File tidak bisa dibaca", ok = false,
                readAll = false)
        }
    }
    private fun importText(text: String) {
        if (BackupMerge.isAccountBackup(text)) { applyAccountBackup(text); return }
        pendingImportText = text
        val box = col().apply { setPadding(dp(20), dp(10), dp(20), dp(10)) }
        val (wrap, pass) = passwordField("Password cadangan")
        box.addView(wrap)
        appDialog("Password cadangan", box, "Impor") {
                thread {
                    try {
                        val plain = String(
                            SessionCrypto.decrypt(pass.text.toString(), text), Charsets.UTF_8)
                        runOnUiThread {
                            if (BackupMerge.isAccountBackup(plain)) applyAccountBackup(plain)
                            else importOldSession(text, pass.text.toString())
                        }
                    } catch (_: Exception) {
                        runOnUiThread { importOldSession(text, pass.text.toString()) }
                    }
                }
            }
    }
    private fun applyAccountBackup(text: String) {
        val snapshot = ImportSnapshot.capture(this)
        var outcome: BackupMerge.Outcome? = null
        var settingsApplied = 0
        val success = try {
            RefreshCoordinator.importTransaction(this) {
                try {
                    BackupMerge.validate(this, text)
                    val root = JSONObject(text)
                    val merged = BackupMerge.merge(this, text)
                    val settings = root.optJSONObject("settings")
                    settings?.keys()?.forEach { key ->
                        // applyTyped enforces the settings
                        // whitelist; count only real restores.
                        if (NewUiStore.applyTyped(
                                this, key, settings.opt(key)))
                            settingsApplied++
                    }
                    val arr = root.optJSONArray("accounts")
                    if (arr != null) for (i in 0 until arr.length()) {
                        val entry = arr.optJSONObject(i) ?: continue
                        val mail = entry.optString("email", "").trim()
                        if (mail.isBlank()) continue
                        accounts().firstOrNull {
                            displayName(it).equals(entry.optString("name"), true) ||
                                it.name.equals(entry.optString("name"), true)
                        }?.let { acc ->
                            // File email only fills a blank;
                            // a valid device email is never
                            // overwritten by an import.
                            if (!acc.meta.email.isNullOrBlank() ||
                                prefS("email_${acc.slot}")
                                    .contains("@")) return@let
                            setPrefS("email_${acc.slot}", mail)
                            AccountMetaStore.update(this, acc.slot) {
                                it.copy(email = mail, emailReadAt = 0L)
                            }
                        }
                    }
                    outcome = merged
                    // Partial import lands (build 87): any
                    // applied account or restored setting is
                    // kept and refreshed; only a file where
                    // nothing landed rolls back. A settings-
                    // only export (accounts=[]) imports too.
                    val landed = merged.applied > 0 ||
                        settingsApplied > 0 ||
                        merged.totalInFile == 0
                    if (!landed) snapshot.restore(this)
                    landed
                } catch (_: Exception) {
                    snapshot.restore(this)
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
        if (!success || outcome == null) {
            recordImportResult(
                "Gagal impor", "File cadangan tidak valid",
                ok = false, readAll = false,
            )
            return
        }
        val merged = outcome!!
        // Combined backup: sessions ride inside the same
        // encrypted file. Restore them into the merged
        // accounts, then refresh what landed. Auto approve
        // is never enabled by an import.
        val sessionEntries = SessionBackup.parseSessionsJson(
            try { JSONObject(text).optJSONArray("sessions") }
            catch (_: Exception) { null })
        if (sessionEntries.isNotEmpty()) {
            toast("Mengimpor sesi...")
            thread {
                val restored = try {
                    SessionBackup.restoreSessions(
                        this, sessionEntries, null,
                        AtomicBoolean(false), false) { _, _, _ -> }
                } catch (_: Exception) { null }
                runOnUiThread {
                    val rows = ArrayList<Triple<String, String, String>>()
                    rows.add(Triple("Akun ditambah", "${merged.added}", "blue"))
                    rows.add(Triple("Diperbarui", "${merged.skipped}", "green"))
                    if (merged.failed > 0)
                        rows.add(Triple("Gagal", "${merged.failed}", "red"))
                    if (settingsApplied > 0)
                        rows.add(Triple("Pengaturan dipulihkan",
                            "$settingsApplied", "blue"))
                    if (restored != null) {
                        rows.add(Triple("Sesi dipulihkan dari file",
                            "${restored.restored}/${restored.totalInFile}",
                            "blue"))
                        if (restored.verified > 0)
                            rows.add(Triple("Terbaca dari server",
                                "${restored.verified}", "green"))
                        if (restored.expiredNames.isNotEmpty()) {
                            rows.add(Triple("Sesi perlu login ulang",
                                "${restored.expiredNames.size}", "red"))
                            rows.add(Triple("Akun perlu login ulang",
                                restored.expiredNames.joinToString(", "),
                                "red"))
                        }
                    }
                    val slots = (merged.appliedSlots +
                        (restored?.restoredSlots ?: emptyList())).distinct()
                    recordImportResult(
                        if (merged.failed > 0 || restored == null ||
                            restored.expiredNames.isNotEmpty() ||
                            restored.notRestoredNames.isNotEmpty())
                            "Impor cadangan sebagian"
                        else "Impor cadangan berhasil",
                        "${merged.added} akun ditambah, " +
                            "${merged.skipped} diperbarui, " +
                            "${restored?.restored ?: 0} sesi dipulihkan",
                        ok = true,
                        readAll = slots.isNotEmpty(),
                        rows = rows,
                        importSlots = slots,
                    )
                }
            }
            return
        }
        val rows = ArrayList<Triple<String, String, String>>()
        rows.add(Triple("Akun ditambah", "${merged.added}", "blue"))
        rows.add(Triple("Diperbarui", "${merged.skipped}", "green"))
        if (merged.failed > 0)
            rows.add(Triple("Gagal", "${merged.failed}", "red"))
        if (settingsApplied > 0)
            rows.add(Triple("Pengaturan dipulihkan",
                "$settingsApplied", "blue"))
        recordImportResult(
            if (merged.failed > 0) "Impor cadangan sebagian"
            else "Impor cadangan berhasil",
            "${merged.added} akun ditambah, ${merged.skipped} diperbarui" +
                if (merged.failed > 0) ", ${merged.failed} gagal" else "",
            ok = true,
            // Refresh only the slots that landed; an empty
            // target list would mean every account.
            readAll = merged.appliedSlots.isNotEmpty(),
            rows = rows,
            importSlots = merged.appliedSlots,
        )
    }
    private fun importOldSession(text: String, password: String) {
        // Hasil terakhir langsung menunjukkan import berjalan,
        // bukan hasil lama seolah tidak terjadi apa-apa.
        setPrefS("last_backup",
            "Impor sesi berjalan · mulai " +
                formatTime(System.currentTimeMillis()))
        recordLastResult("Impor sesi berjalan", emptyList())
        toast("Mengimpor sesi...")
        render()
        val snapshot = ImportSnapshot.capture(this)
        thread {
            try {
                // Wrong password/corrupt file throws here,
                // before any account or cookie is touched.
                SessionBackup.peekImport(this, text, password)
                RefreshCoordinator.beginSuccessfulImport(this)
                val outcome = SessionBackup.importSessions(
                    this, text, password, AtomicBoolean(false), true)
                { done, total, _ ->
                    runOnUiThread {
                        setPrefS("last_backup",
                            "Impor sesi berjalan · $done dari $total · " +
                                formatTime(System.currentTimeMillis()))
                        recordLastResult("Impor sesi berjalan", listOf(
                            Triple("Progres", "$done/$total", "blue")))
                    }
                }
                runOnUiThread {
                    // Build 69: satu sumber kebenaran hitungan.
                    // Build 68 menjumlah needManual (expired +
                    // unchecked) DITAMBAH expired dan unchecked
                    // lagi, jadi 32 akun tampil 64. Sekarang tiap
                    // sesi di file masuk tepat satu kelompok dan
                    // total kelompok tidak melebihi isi file.
                    val notRestored = outcome.notRestoredNames.size
                    val expired = outcome.expiredNames.size
                    val unread = outcome.uncheckedNames.size
                    val notOnDevice = outcome.notOnDeviceNames.size
                    val parts = ArrayList<String>()
                    parts.add("${outcome.restored} sesi dipulihkan" +
                        " dari ${outcome.totalInFile} di file")
                    if (outcome.verified > 0)
                        parts.add("${outcome.verified} terbaca dari server")
                    if (expired > 0)
                        parts.add("$expired sesi perlu login ulang: " +
                            outcome.expiredNames.joinToString(", "))
                    if (unread > 0)
                        parts.add("$unread sesi gagal dibaca dari " +
                            "server: " +
                            outcome.uncheckedNames.joinToString(", "))
                    if (notRestored > 0)
                        parts.add("$notRestored sesi tidak terpulihkan")
                    if (notOnDevice > 0)
                        parts.add("$notOnDevice akun tidak ada di perangkat")
                    val detail = parts.joinToString(". ") + "."
                    val partial = expired + unread + notRestored + notOnDevice
                    val rows = ArrayList<Triple<String, String, String>>()
                    rows.add(Triple("Sesi dipulihkan dari file",
                        "${outcome.restored}/${outcome.totalInFile}", "blue"))
                    if (outcome.verified > 0)
                        rows.add(Triple("Terbaca dari server",
                            "${outcome.verified}", "green"))
                    if (expired > 0) {
                        rows.add(Triple("Sesi perlu login ulang",
                            "$expired", "red"))
                        rows.add(Triple("Akun perlu login ulang",
                            outcome.expiredNames.joinToString(", "), "red"))
                    }
                    if (unread > 0) {
                        rows.add(Triple("Sesi gagal dibaca dari server",
                            "$unread", "red"))
                        rows.add(Triple("Akun gagal dibaca",
                            outcome.uncheckedNames.joinToString(", "), "red"))
                    }
                    if (notRestored > 0)
                        rows.add(Triple("Sesi tidak terpulihkan",
                            "$notRestored", "red"))
                    if (notOnDevice > 0)
                        rows.add(Triple("Akun tidak ada di perangkat",
                            "$notOnDevice", "red"))
                    // Partial session import lands (build
                    // 87): restored slots refresh even when
                    // others failed; core already queued the
                    // same slots and the queue dedups.
                    val landed = outcome.restored > 0
                    recordImportResult(
                        if (partial > 0) "Impor sesi sebagian"
                        else "Impor sesi berhasil",
                        detail, ok = landed,
                        readAll = landed &&
                            outcome.restoredSlots.isNotEmpty(),
                        rows = rows,
                        importSlots = outcome.restoredSlots)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    snapshot.restore(this@FinalUiActivity)
                    recordImportResult("Gagal impor sesi",
                        "Password salah atau file sesi tidak valid",
                        ok = false, readAll = false)
                }
            }
        }
    }

    // ---------- Pengaturan ----------
    // ---- Old-settings backend, ready for the GPT+ design ----
    // Frekuensi pemeriksaan, tidur otomatis, backup otomatis,
    // pengingat ekspor sesi, bahasa, mode privasi, notifikasi
    // balasan/kuota and cek update all keep their real
    // SettingsPrefs/scheduler wiring; only their group layout
    // waits for the approved design.
    private fun setCheckFreq(value: String) {
        SettingsPrefs.setCheckFreq(this, value)
        try { UnreadScheduler.scheduleAll(this) } catch (_: Exception) {}
    }
    private fun setAutoBackup(on: Boolean, freq: String? = null) {
        SettingsPrefs.setAutoBackup(this, on)
        if (freq != null) SettingsPrefs.setAutoBackupFreq(this, freq)
        AutoBackupScheduler.reschedule(this)
    }
    private fun runAutoBackupNow(done: (Boolean) -> Unit) {
        thread {
            val ok = try { AutoBackup.runNow(this) } catch (_: Exception) { false }
            runOnUiThread { done(ok) }
        }
    }
    private fun setSessionReminder(on: Boolean, days: Int? = null) {
        SettingsPrefs.setSessionReminder(this, on)
        if (days != null) SettingsPrefs.setSessionReminderIntervalDays(this, days)
        SessionReminderScheduler.reschedule(this)
        if (on) SessionReminder.checkNow(this)
    }
    private fun exportSessions(password: String, done: (String) -> Unit) {
        thread {
            val outcome = try {
                SessionBackup.exportSessions(
                    this, password, AtomicBoolean(false)) { _, _, _ -> }
            } catch (_: Exception) { null }
            runOnUiThread {
                done(when {
                    outcome == null -> "Ekspor sesi gagal"
                    outcome.saved > 0 ->
                        "Sesi ${outcome.saved} akun diekspor ke Downloads"
                    else -> "Tidak ada sesi yang bisa diekspor"
                })
            }
        }
    }
    private fun checkUpdate(done: (String) -> Unit) {
        UpdateChecker.checkOnce(this) {
            done(when {
                UpdateChecker.updateAvailable("1.6.0") ->
                    "Versi ${UpdateChecker.latestVersion} tersedia"
                UpdateChecker.latestVersion != null -> "Sudah versi terbaru"
                else -> "Pemeriksaan update belum berhasil"
            })
        }
    }
    private fun pageSettings() {
        title("Pengaturan", false)
        menuCard(R.drawable.ic_bell, "Notifikasi",
            "Per agen, per kategori, suara, getar, isi notifikasi, jam tenang, tes notifikasi, reset notifikasi") { go("NotifGroup") }
        menuCard(R.drawable.ic_shield, "Keamanan", "PIN khusus aplikasi, riwayat keamanan") { go("KeamananGroup") }
        menuCard(R.drawable.ic_database, "Data", "Hapus semua data dengan ketik HAPUS") { go("DataGroup") }
        menuCard(R.drawable.ic_battery, "Keadaan aplikasi",
            "Data baterai, pemeriksaan tidur, pemeriksaan gagal") { go("KeadaanGroup") }
        menuCard(R.drawable.ic_help, "Bantuan", "FAQ, Privasi, Ketentuan, Tentang") { go("BantuanGroup") }
        menuCard(R.drawable.ic_gear, "Pengaturan tambahan",
            "Preferensi aplikasi, otomatisasi dan pembaruan") { go("PengaturanTambahan") }
    }

    // ---- Pengaturan tambahan (GPT+ Opsi B, design final) ----
    private data class ExtraOption(val label: String, val value: String,
                                   val dot: Int = 0)
    /** Anchored dropdown panel under the row, accent-tinted,
     *  check on the current choice, colour dot for accents. */
    private fun extraDropdown(anchor: View, options: List<ExtraOption>,
                              current: String, pick: (ExtraOption) -> Unit) {
        val panel = col().apply {
            background = bg(intArrayOf(tint(0.95f), tint(0.84f)), 18, line)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val scrollPanel = ScrollView(this).apply {
            clipToPadding = false; addView(panel)
        }
        val popup = android.widget.PopupWindow(scrollPanel,
            (resources.displayMetrics.widthPixels * 0.52).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
                Color.TRANSPARENT))
            elevation = dp(8).toFloat()
        }
        options.forEachIndexed { i, option ->
            if (i > 0) dividerH(panel)
            val r = row().apply {
                isClickable = true; setPadding(dp(2), dp(12), dp(2), dp(12))
                setOnClickListener { popup.dismiss(); pick(option) }
            }
            if (option.dot != 0) r.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(option.dot) }
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                    .apply { rightMargin = dp(12) }
            })
            val selected = option.value == current
            r.addView(text(option.label, 16, selected,
                if (selected) blue else navy).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            if (selected) r.addView(icon(R.drawable.ic_radio_filled, 24, blue))
            else if (option.value == SettingsPrefs.ACCENT_CUSTOM)
                r.addView(icon(R.drawable.ic_chev, 20, blue))
            panel.addView(r)
        }
        // Build 87: cap the popup to the space that is
        // actually free and open it above the row when the
        // space below (minus the navigation bar) is too
        // small, instead of clipping the last options.
        val anchorLoc = IntArray(2); anchor.getLocationOnScreen(anchorLoc)
        val screenH = resources.displayMetrics.heightPixels
        val below = screenH - navBarBottomPx - (anchorLoc[1] + anchor.height)
        val above = anchorLoc[1] - dp(48)
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(
                (resources.displayMetrics.widthPixels * 0.52).toInt(),
                View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val wanted = panel.measuredHeight + dp(8)
        val xOff = anchor.width -
            (resources.displayMetrics.widthPixels * 0.52).toInt()
        if (wanted <= below) {
            popup.height = ViewGroup.LayoutParams.WRAP_CONTENT
            popup.showAsDropDown(anchor, xOff, dp(4))
        } else if (above > below) {
            popup.height = minOf(wanted, above)
            popup.showAsDropDown(anchor, xOff, -(anchor.height + popup.height + dp(4)))
        } else {
            popup.height = maxOf(dp(120), below)
            popup.showAsDropDown(anchor, xOff, dp(4))
        }
    }
    private fun extraRow(parent: LinearLayout, iconRes: Int, label: String,
                         value: String, dot: Int = 0,
                         options: List<ExtraOption>, current: String,
                         pick: (ExtraOption) -> Unit) {
        val r = row().apply { isClickable = true }
        r.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT)
            addView(icon(iconRes, 24, blue).apply {
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24),
                    Gravity.CENTER) })
        })
        r.addView(dividerV())
        r.addView(text(label, 16, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        if (dot != 0) r.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(dot) }
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                .apply { rightMargin = dp(10) }
        })
        r.addView(text(value, 12, false, muted))
        r.addView(icon(R.drawable.ic_chev_down, 20, blue).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                .apply { leftMargin = dp(8) } })
        r.setOnClickListener { extraDropdown(r, options, current, pick) }
        parent.addView(r, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
    }
    private fun extraToggle(parent: LinearLayout, iconRes: Int,
                            label: String, value: Boolean,
                            change: (Boolean) -> Unit) {
        val r = row()
        r.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT)
            addView(icon(iconRes, 24, blue).apply {
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24),
                    Gravity.CENTER) })
        })
        r.addView(dividerV())
        r.addView(text(label, 16, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        r.addView(switchView(value, label, change))
        parent.addView(r, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
    }
    /** Custom accent colour picker (option 1): opened only
     *  after "Kustom" is picked in the Warna aksen dropdown.
     *  RGB sliders like the old app, in the 1.6.0 gradient
     *  dialog; saves to the existing ACCENT_CUSTOM storage. */
    private fun showCustomColorPicker() {
        var picked = SettingsPrefs.customAccentColor(this)
        val channels = intArrayOf(Color.red(picked), Color.green(picked),
            Color.blue(picked))
        val box = col()
        val strip = View(this).apply {
            background = bg(intArrayOf(picked, picked), 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
                .apply { topMargin = dp(12) }
        }
        val hex = text(String.format("#%06X", picked and 0xFFFFFF),
            12, true, muted, Gravity.CENTER).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8); bottomMargin = dp(6) } }
        box.addView(strip); box.addView(hex)
        val letters = listOf("R", "G", "B")
        val channelColors = listOf(Color.rgb(229, 72, 77),
            Color.rgb(22, 163, 74), Color.rgb(0, 139, 245))
        letters.forEachIndexed { index, letter ->
            val r = row().apply { setPadding(0, dp(6), 0, dp(6)) }
            r.addView(text(letter, 16, true, channelColors[index],
                Gravity.CENTER).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24),
                    ViewGroup.LayoutParams.WRAP_CONTENT) })
            val value = text(channels[index].toString(), 12, true, navy,
                Gravity.END).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36),
                    ViewGroup.LayoutParams.WRAP_CONTENT) }
            val slider = SeekBar(this).apply {
                max = 255; progress = channels[index]
                progressTintList = android.content.res.ColorStateList
                    .valueOf(channelColors[index])
                thumbTintList = android.content.res.ColorStateList
                    .valueOf(channelColors[index])
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(8); rightMargin = dp(4) }
                setOnSeekBarChangeListener(object :
                    SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?,
                            v: Int, fromUser: Boolean) {
                        channels[index] = v; value.text = v.toString()
                        picked = Color.rgb(channels[0], channels[1],
                            channels[2])
                        strip.background = bg(intArrayOf(picked, picked), 14)
                        hex.text = String.format("#%06X",
                            picked and 0xFFFFFF)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            r.addView(slider); r.addView(value); box.addView(r)
        }
        appDialog("Warna kustom", box, "Terapkan") {
            SettingsPrefs.setCustomAccentColor(this, picked)
            SettingsPrefs.setAccent(this, SettingsPrefs.ACCENT_CUSTOM)
            recreate()
        }
    }
    private fun pageExtraSettings() {
        title("Pengaturan tambahan")
        add(content, text("Preferensi aplikasi", 12, false, muted))
        val pref = card(content, 8)
        val themeNow = SettingsPrefs.theme(this)
        extraRow(pref, R.drawable.ic_sun, "Tema",
            when (themeNow) {
                SettingsPrefs.THEME_DARK -> "Gelap"
                SettingsPrefs.THEME_LIGHT -> "Terang"
                else -> "Ikuti perangkat" },
            options = listOf(
                ExtraOption("Terang", SettingsPrefs.THEME_LIGHT),
                ExtraOption("Gelap", SettingsPrefs.THEME_DARK),
                ExtraOption("Ikuti perangkat", SettingsPrefs.THEME_SYSTEM)),
            current = themeNow) { o ->
            SettingsPrefs.setTheme(this, o.value); recreate() }
        dividerH(pref)
        val accentNow = SettingsPrefs.accent(this)
        val accentOptions = listOf(
            ExtraOption("Biru", SettingsPrefs.ACCENT_BLUE,
                Color.rgb(0, 139, 245)),
            ExtraOption("Hijau", SettingsPrefs.ACCENT_GREEN,
                Accents.byKey(SettingsPrefs.ACCENT_GREEN).color),
            ExtraOption("Toska", SettingsPrefs.ACCENT_TEAL,
                Accents.byKey(SettingsPrefs.ACCENT_TEAL).color),
            ExtraOption("Jingga", SettingsPrefs.ACCENT_ORANGE,
                Accents.byKey(SettingsPrefs.ACCENT_ORANGE).color),
            ExtraOption("Kustom", SettingsPrefs.ACCENT_CUSTOM,
                SettingsPrefs.customAccentColor(this)))
        extraRow(pref, R.drawable.ic_palette, "Warna aksen",
            accentOptions.firstOrNull { it.value == accentNow }?.label
                ?: "Biru",
            dot = blue, options = accentOptions, current = accentNow) { o ->
            if (o.value == SettingsPrefs.ACCENT_CUSTOM) showCustomColorPicker()
            else { SettingsPrefs.setAccent(this, o.value); recreate() } }
        dividerH(pref)
        val textNow = SettingsPrefs.textSize(this)
        extraRow(pref, R.drawable.ic_type, "Ukuran teks",
            when (textNow) {
                SettingsPrefs.TEXT_SMALL -> "Kecil"
                SettingsPrefs.TEXT_LARGE -> "Besar"
                else -> "Standar" },
            options = listOf(
                ExtraOption("Kecil", SettingsPrefs.TEXT_SMALL),
                ExtraOption("Standar", "standar"),
                ExtraOption("Besar", SettingsPrefs.TEXT_LARGE)),
            current = textNow) { o ->
            SettingsPrefs.setTextSize(this, o.value); recreate() }
        dividerH(pref)
        val langNow = SettingsPrefs.languageMode(this)
        extraRow(pref, R.drawable.ic_globe, "Bahasa",
            when (langNow) {
                SettingsPrefs.LANG_EN -> "English"
                SettingsPrefs.LANG_SYSTEM -> "Ikuti perangkat"
                else -> "Indonesia" },
            options = listOf(
                ExtraOption("Indonesia", SettingsPrefs.LANG_ID),
                ExtraOption("English", SettingsPrefs.LANG_EN),
                ExtraOption("Ikuti perangkat", SettingsPrefs.LANG_SYSTEM)),
            current = langNow) { o ->
            SettingsPrefs.setLanguage(this, o.value); recreate() }
        dividerH(pref)
        extraToggle(pref, R.drawable.ic_shield, "Mode privasi",
            SettingsPrefs.isPrivacyMode(this)) { v ->
            SettingsPrefs.setPrivacyMode(this, v)
            toast(if (v) "Mode privasi aktif" else "Mode privasi mati") }

        spacer(content, 14)
        add(content, text("Otomatisasi dan pembaruan", 12, false, muted))
        val auto = card(content, 8)
        val freqNow = SettingsPrefs.checkFreq(this)
        extraRow(auto, R.drawable.ic_clock, "Frekuensi cek",
            when (freqNow) {
                SettingsPrefs.FREQ_OFTEN -> "15 menit"
                SettingsPrefs.FREQ_LOW -> "4 jam"
                else -> "1 jam" },
            options = listOf(
                ExtraOption("15 menit", SettingsPrefs.FREQ_OFTEN),
                ExtraOption("1 jam", SettingsPrefs.FREQ_NORMAL),
                ExtraOption("4 jam", SettingsPrefs.FREQ_LOW)),
            current = freqNow) { o ->
            setCheckFreq(o.value); render() }
        dividerH(auto)
        extraToggle(auto, R.drawable.ic_moon, "Tidur otomatis",
            SettingsPrefs.isAutoSleep(this)) { v ->
            SettingsPrefs.setAutoSleep(this, v)
            if (v) applyAutoSleep() }
        dividerH(auto)
        extraToggle(auto, R.drawable.ic_database, "Backup otomatis",
            SettingsPrefs.isAutoBackup(this)) { v ->
            setAutoBackup(v)
            toast(if (v) "Backup otomatis aktif" else "Backup otomatis mati") }
        dividerH(auto)
        extraToggle(auto, R.drawable.ic_bell, "Pengingat ekspor sesi",
            SettingsPrefs.isSessionReminder(this)) { v ->
            setSessionReminder(v) }
        dividerH(auto)
        val updateRow = row().apply { isClickable = true }
        updateRow.addView(FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT)
            addView(icon(R.drawable.ic_refresh, 24, blue).apply {
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24),
                    Gravity.CENTER) })
        })
        updateRow.addView(dividerV())
        updateRow.addView(text("Cek update", 16, true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        val versionText = text("1.6.0", 12, false, muted)
        updateRow.addView(versionText)
        updateRow.addView(icon(R.drawable.ic_chev, 20, blue).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                .apply { leftMargin = dp(8) } })
        updateRow.setOnClickListener {
            versionText.text = UiText.tr(this, "Memeriksa...")
            checkUpdate { result ->
                versionText.text = "1.6.0"; toast(result) }
        }
        auto.addView(updateRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
    }
    private fun pageNotifGroup() {
        title("Notifikasi")
        menuCard(R.drawable.ic_person, "Per agen") { go("PerAgen") }
        menuCard(R.drawable.ic_list, "Per kategori") { go("PerKategori") }
        menuCard(R.drawable.ic_volume, "Suara") { go("Suara") }
        menuCard(R.drawable.ic_vibrate, "Getar") { go("Getar") }
        menuCard(R.drawable.ic_file, "Isi notifikasi") { go("IsiNotif") }
        menuCard(R.drawable.ic_moon, "Jam tenang") { go("JamTenang") }
        menuCard(R.drawable.ic_bell, "Tes notifikasi") { go("TesNotif") }
        menuCard(R.drawable.ic_refresh, "Reset notifikasi") { go("ResetNotif") }
    }
    private fun pagePerAgent() {
        title("Per agen")
        content.addView(searchField("Cari akun...", agentQuery) { q ->
            agentQuery = q; renderAgentsList()
        })
        val dropdownRow = row()
        dropdownRow.addView(dropdown("Semua akun",
            listOf("Semua akun", "Aktifkan semua", "Nonaktifkan semua"), "Semua akun") { pick ->
            when (pick) {
                "Aktifkan semua" -> accounts().forEach {
                    NewUiStore.setBool(this,
                        NotificationGate.agentSwitchKey(it.slot), true) }
                "Nonaktifkan semua" -> accounts().forEach {
                    NewUiStore.setBool(this,
                        NotificationGate.agentSwitchKey(it.slot), false) }
            }
            if (pick != "Semua akun") toast("$pick selesai")
            render()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })
        add(content, dropdownRow)
        val box = col(); agentsListBox = box; add(content, box)
        renderAgentsList()
        spacer(content, 10)
        add(content, text("Tidak mengubah status tidur atau sesi akun.", 12, false, muted))
    }
    private fun renderAgentsList() {
        val box = agentsListBox ?: return
        box.removeAllViews()
        val list = accounts().filter {
            agentQuery.isBlank() || displayName(it).contains(agentQuery, true) ||
                emailOf(it).contains(agentQuery, true)
        }
        if (list.isEmpty()) {
            spacer(box, 8)
            val c = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
                gravity = Gravity.CENTER_HORIZONTAL
            }
            c.addView(icon(R.drawable.ic_person, 24, blue)); spacer(c, 10)
            c.addView(text("Belum ada akun", 16, true, navy, Gravity.CENTER))
            box.addView(c); return
        }
        list.forEach { a ->
            val c = col().apply {
                background = cardBg(); setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            val r = row(); r.addView(avatar(a, 48))
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            }
            t.addView(textRaw(displayName(a), 16, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (emailOf(a).contains("@")) t.addView(
            textRaw(emailOf(a), 12, false, muted).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            r.addView(t)
            // Slot-keyed switch (build 87): rename-safe, and
            // agentAllowed migrates any legacy name key once.
            r.addView(switchView(
                NotificationGate.agentAllowed(this, a.slot, a.name),
                displayName(a)) { v ->
                NewUiStore.setBool(this,
                    NotificationGate.agentSwitchKey(a.slot), v)
            })
            c.addView(r)
            box.addView(c, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        }
    }
    private fun pagePerCategory() {
        title("Per kategori"); val c = card()
        NotificationGate.CATEGORIES.forEach { cat ->
            toggleRow(c, cat, iconRes = categoryIcon(cat),
                value = prefs("notif_cat_$cat", true)) { setPref("notif_cat_$cat", it) }
        }
    }
    private fun pageSoundVibrate(sound: Boolean) {
        title(if (sound) "Suara" else "Getar")
        val key = if (sound) "notif_sound" else "notif_vibrate"
        val onLabel = if (sound) "Suara bawaan perangkat" else "Getar bawaan perangkat"
        val offLabel = if (sound) "Tanpa suara" else "Tanpa getar"
        val c = card()
        radioRow(c, onLabel, iconRes = if (sound) R.drawable.ic_volume else R.drawable.ic_vibrate,
            selected = prefs(key, true)) { setPref(key, true); render() }
        radioRow(c, offLabel, iconRes = if (sound) R.drawable.ic_volume else R.drawable.ic_vibrate,
            selected = !prefs(key, true)) { setPref(key, false); render() }
        val preview = card(content, 8)
        preview.addView(text("Pratinjau", 16, true))
        preview.addView(text(when {
            sound && prefs(key, true) -> "Notifikasi berbunyi dengan suara bawaan perangkat"
            sound -> "Notifikasi tampil tanpa suara"
            prefs(key, true) -> "Notifikasi bergetar"
            else -> "Notifikasi tampil tanpa getar"
        }, 12, false, muted))
        secondary(if (sound) "Tes suara" else "Tes getar", 14,
            iconRes = if (sound) R.drawable.ic_volume else R.drawable.ic_vibrate) {
            try {
                if (sound) {
                    if (prefs(key, true))
                        RingtoneManager.getRingtone(this,
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
                    else toast("Suara dimatikan")
                } else {
                    if (prefs(key, true)) {
                        // Build 95: VibratorManager di API 31+,
                        // amplitude eksplisit, waveform fallback.
                        val vib = if (Build.VERSION.SDK_INT >= 31)
                            getSystemService(
                                android.os.VibratorManager::class.java)
                                ?.defaultVibrator
                        else @Suppress("DEPRECATION")
                            getSystemService(android.os.Vibrator::class.java)
                        if (vib == null || !vib.hasVibrator())
                            toast("Getar tidak tersedia di perangkat ini")
                        else try {
                            vib.vibrate(android.os.VibrationEffect
                                .createWaveform(
                                    longArrayOf(0, 250, 100, 250),
                                    intArrayOf(0, 255, 0, 255), -1))
                        } catch (_: Exception) {
                            @Suppress("DEPRECATION")
                            vib.vibrate(400)
                        }
                    } else toast("Getar dimatikan")
                }
            } catch (e: Exception) {
                // Getar/suara gagal tidak boleh bikin app FC.
                toast(if (sound) "Suara tidak bisa diputar" else "Getar tidak bisa dijalankan")
            }
        }
        primary("Simpan", 8, iconRes = R.drawable.ic_save) { toast("Disimpan"); back() }
    }
    private fun pageNotifContent() {
        title("Isi notifikasi"); val c = card()
        listOf("Nama akun dan jenis kejadian", "Tampilkan isi pesan", "Sembunyikan detail")
            .forEach { option ->
                radioRow(c, option, iconRes = R.drawable.ic_file,
                    selected = prefS("notif_content", "Nama akun dan jenis kejadian") == option) {
                    setPrefS("notif_content", option); render()
                }
            }
        val preview = card(content, 8)
        preview.addView(text("Pratinjau", 16, true))
        val (t, body) = NotificationGate.content(this, "Pesan baru", "Dinosaurus",
            "Pesan baru", "Dinosaurus · Pesan baru masuk")
        preview.addView(text(t, 16, true))
        preview.addView(text(body, 12, false, muted))
        primary("Simpan", iconRes = R.drawable.ic_save) { toast("Disimpan"); back() }
    }
    private fun pageQuiet() {
        title("Jam tenang")
        val c = card()
        toggleRow(c, "Jam tenang", "Bunyi notifikasi ditahan pada jam ini",
            iconRes = R.drawable.ic_moon, value = prefs("quiet_enabled")) {
            setPref("quiet_enabled", it)
            NewUiStore.setBool(this, "quiet_enabled", it)
        }
        fun timePill(label: String, key: String, fallback: String): LinearLayout {
            val wrap = col()
            // "Selesai" here is the quiet-hours end time, so
            // English reads End, not the Done of other pages.
            // Build 95: bahasa tidak campur. EN Start/End,
            // ID Mulai/Selesai (textRaw lama melewati
            // terjemahan Mulai).
            val shown = when {
                !UiText.english(this@FinalUiActivity) -> label
                label == "Selesai" -> "End"
                else -> "Start"
            }
            wrap.addView(textRaw(shown, 12, false, muted, Gravity.CENTER))
            val pillBtn = appButton(prefS(key, fallback),
                iconRes = R.drawable.ic_clock, filled = true,
                radiusDp = 24, rawLabel = true) {
                val raw = prefS(key, fallback).replace('.', ':').split(':')
                val h = raw.getOrNull(0)?.toIntOrNull() ?: 22
                val m = raw.getOrNull(1)?.toIntOrNull() ?: 0
                TimePickerDialog(this@FinalUiActivity, { _, hour, minute ->
                    setPrefS(key, String.format(Locale.US, "%02d.%02d", hour, minute))
                    render()
                }, h, m, true).show()
            }
            wrap.addView(pillBtn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            return wrap
        }
        val times = row()
        times.addView(timePill("Mulai", "quiet_start", "22.00"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(8) })
        times.addView(timePill("Selesai", "quiet_end", "07.00"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        add(content, times, 8)
        val daysCard = card(content, 8)
        daysCard.addView(text("Hari", 16, true)); spacer(daysCard, 8)
        val chips = row(Gravity.CENTER)
        val enDays = UiText.english(this)
        listOf("Senin" to if (enDays) "Mon" else "Sen",
            "Selasa" to if (enDays) "Tue" else "Sel",
            "Rabu" to if (enDays) "Wed" else "Rab",
            "Kamis" to if (enDays) "Thu" else "Kam",
            "Jumat" to if (enDays) "Fri" else "Jum",
            "Sabtu" to if (enDays) "Sat" else "Sab",
            "Minggu" to if (enDays) "Sun" else "Min").forEach { (day, short) ->
            val on = prefs("quiet_$day", true)
            chips.addView(appButton(short, filled = on,
                heightDp = 48, textSp = 12, radiusDp = 20,
                rawLabel = true) {
                setPref("quiet_$day", !on); render()
            }, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(4) })
        }
        daysCard.addView(chips)
        primary("Simpan", iconRes = R.drawable.ic_save) {
            NewUiStore.setStr(this, "quiet_start", prefS("quiet_start", "22.00"))
            NewUiStore.setStr(this, "quiet_end", prefS("quiet_end", "07.00"))
            NewUiStore.setBool(this, "quiet_enabled", prefs("quiet_enabled"))
            toast("Jam tenang disimpan"); back()
        }
    }
    private fun pageTestNotif() {
        title("Tes notifikasi")
        val permission = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val c = card()
        fun statusRow(iconRes: Int, label: String, value: String) {
            val r = row()
            r.addView(icon(iconRes, 24, blue)); r.addView(dividerV())
            r.addView(text(label, 16, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            r.addView(text(value, 16, false, navy, Gravity.END).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            })
            c.addView(r, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
        }
        statusRow(R.drawable.ic_bell, "Izin notifikasi",
            if (permission) "Diizinkan" else "Belum diizinkan")
        statusRow(R.drawable.ic_volume, "Suara",
            if (prefs("notif_sound", true)) "Aktif" else "Mati")
        statusRow(R.drawable.ic_vibrate, "Getar",
            if (prefs("notif_vibrate", true)) "Aktif" else "Mati")
        statusRow(R.drawable.ic_moon, "Jam tenang",
            if (NotificationGate.inQuietHours(this)) "Sedang aktif" else "Tidak aktif")
        statusRow(R.drawable.ic_history, "Hasil terakhir",
            prefS("notif_test_result", "Belum diuji"))
        if (!permission) secondary("Minta izin notifikasi", 14, iconRes = R.drawable.ic_bell) {
            if (Build.VERSION.SDK_INT >= 33)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        primary("Kirim tes notifikasi", iconRes = R.drawable.ic_bell) {
            val result = NotificationGate.postTest(this)
            setPrefS("notif_test_result",
                "$result · ${formatTime(System.currentTimeMillis())}")
            toast(result); render()
        }
    }
    private fun pageResetNotif() {
        title("Reset notifikasi")
        val c = card()
        val r = row()
        r.addView(icon(R.drawable.ic_refresh, 24, blue)); r.addView(dividerV())
        r.addView(text("Pengaturan notifikasi kembali ke bawaan. " +
            "Akun, sesi, dan cadangan tidak dihapus.", 16, false, navy).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        c.addView(r)
        primary("Reset notifikasi", iconRes = R.drawable.ic_refresh) {
            NewUiStore.removeByPrefix(this,
                "final_notif_", "final_quiet_", "quiet_")
            toast("Notifikasi direset ke bawaan"); back()
        }
    }

    private fun pageSecurityGroup() {
        title("Keamanan")
        menuCard(R.drawable.ic_lock, "PIN khusus app") { go("PIN") }
        menuCard(R.drawable.ic_file, "Riwayat keamanan") { go("RiwayatKeamanan") }
    }
    private fun pagePin() {
        title("PIN khusus app")
        val status = card()
        val sr = row()
        sr.addView(icon(R.drawable.ic_shield, 24, blue)); sr.addView(dividerV())
        val st = col().apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        st.addView(text("Status PIN", 12, false, muted))
        st.addView(text(if (NewUiStore.hasPin(this)) "Aktif" else "Belum aktif", 16, true))
        sr.addView(st)
        status.addView(sr)
        if (!NewUiStore.hasPin(this)) {
            spacer(content, 12); add(content, text("PIN baru 6 digit", 16, true))
            var newPin = ""
            val boxCard = card(content, 8); boxCard.gravity = Gravity.CENTER_HORIZONTAL
            pinBoxes(boxCard) { newPin = it }
            spacer(content, 12); add(content, text("Konfirmasi PIN", 16, true))
            var confirmPin = ""
            val confirmCard = card(content, 8); confirmCard.gravity = Gravity.CENTER_HORIZONTAL
            pinBoxes(confirmCard) { confirmPin = it }
            primary("Buat PIN", iconRes = R.drawable.ic_lock) {
                if (newPin.length != 6 || newPin != confirmPin)
                    toast("PIN harus 6 digit dan sama")
                else {
                    NewUiStore.setPin(this, newPin)
                    security("PIN dibuat", true); toast("PIN aktif"); render()
                }
            }
        } else {
            val c = card(content, 8)
            val available = biometricAvailable()
            toggleRow(c, "Biometrik",
                if (available) "Kunci perangkat sebagai alternatif"
                else "Tidak tersedia di perangkat ini",
                iconRes = R.drawable.ic_fingerprint,
                value = prefs("biometric") && available) { v ->
                if (v && !available) { toast("Biometrik tidak tersedia"); render() }
                else setPref("biometric", v)
            }
            spacer(content, 12); add(content, text("Kunci otomatis", 16, true))
            val options = card(content, 8)
            listOf("Segera", "1 menit", "5 menit", "15 menit", "30 menit").forEach { option ->
                radioRow(options, option, iconRes = R.drawable.ic_clock,
                    selected = prefS("auto_lock", "Segera") == option) {
                    setPrefS("auto_lock", option); render()
                }
            }
            secondary("Ganti PIN", 14, iconRes = R.drawable.ic_key) { changePinDialog() }
            secondary("Hapus PIN", 8, true, R.drawable.ic_trash) { deletePinDialog() }
        }
    }
    private fun changePinDialog() {
        val box = col().apply { setPadding(dp(20), dp(10), dp(20), dp(10)) }
        val (wrapOld, old) = passwordField("PIN lama 6 digit")
        val (wrapNew, new) = passwordField("PIN baru 6 digit")
        box.addView(wrapOld); box.addView(wrapNew)
        appDialog("Ganti PIN", box, "Simpan") {
                if (!verifyPin(old.text.toString()) ||
                    new.text.length != 6 || !new.text.all { it.isDigit() }) {
                    security("Ganti PIN", false)
                    toast("PIN lama salah atau PIN baru tidak valid")
                } else {
                    NewUiStore.setPin(this, new.text.toString())
                    security("Ganti PIN", true); toast("PIN diganti")
                }
            }
    }
    private fun deletePinDialog() {
        val box = col().apply { setPadding(dp(20), dp(10), dp(20), dp(10)) }
        val (wrap, old) = passwordField("PIN 6 digit")
        box.addView(wrap)
        appDialog("Hapus PIN", box, "Hapus", true) {
                if (!verifyPin(old.text.toString())) {
                    security("Hapus PIN", false); toast("PIN salah")
                } else {
                    NewUiStore.clearPin(this); setPref("biometric", false)
                    security("Hapus PIN", true); toast("PIN dihapus"); render()
                }
            }
    }
    private fun pageSecurityHistory() {
        title("Riwayat keamanan")
        val items = NewUiStore.list(this, "final_security")
        if (items.isEmpty()) { emptyState("Belum ada riwayat keamanan",
            iconRes = R.drawable.ic_shield); return }
        items.forEach { item ->
            val c = card(content, 8); val r = row()
            r.addView(icon(R.drawable.ic_shield, 24, blue)); r.addView(dividerV())
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            t.addView(text(item.optString("title"), 16, true))
            t.addView(text(formatTime(item.optLong("at")), 12, false, muted)); r.addView(t)
            r.addView(pill(if (item.optBoolean("ok")) "Berhasil" else "Gagal",
                if (item.optBoolean("ok")) green else red))
            c.addView(r)
        }
    }
    private fun pageDataGroup() {
        title("Data")
        menuCard(R.drawable.ic_trash, "Hapus semua data") { go("HapusData") }
        menuCard(R.drawable.ic_warn, "Hasil hapus sebagian") { go("HasilHapus") }
        menuCard(R.drawable.ic_file, "Riwayat hapus") { go("RiwayatHapus") }
    }
    private fun pageDeleteAll() {
        title("Hapus semua data")
        val c = card()
        listOf(
            R.drawable.ic_person to "Akun dan sesi termasuk foto profil dan label",
            R.drawable.ic_gear to "Pengaturan aplikasi termasuk PIN",
            R.drawable.ic_database to "Cadangan dalam aplikasi",
            R.drawable.ic_file to "Riwayat keamanan dan data lokal"
        ).forEach { (iconRes, label) ->
            val r = row()
            r.addView(icon(iconRes, 24, blue)); r.addView(dividerV())
            r.addView(text(label, 16, false, navy).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            c.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        c.addView(text("Penghapusan tidak dapat dibatalkan. " +
            "File di luar aplikasi tidak ikut dihapus.", 12, false, muted))
        val word = input("Ketik HAPUS"); content.addView(word)
        var deleteBtn: View? = null
        primary("Hapus semua data", enabled = false, iconRes = R.drawable.ic_trash,
            danger = true) {
            if (NewUiStore.hasPin(this)) {
                val box = col().apply { setPadding(dp(20), dp(10), dp(20), dp(10)) }
                val (wrap, pin) = passwordField("PIN 6 digit")
                box.addView(wrap)
                appDialog("Verifikasi PIN", box, "Hapus", true) {
                        if (verifyPin(pin.text.toString())) runWipe()
                        else toast("PIN salah")
                    }
            } else runWipe()
        }
        deleteBtn = content.getChildAt(content.childCount - 1)
        word.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val enabled = s?.toString() == "HAPUS" ||
                    s?.toString() == "DELETE"
                deleteBtn?.isEnabled = enabled
                deleteBtn?.isClickable = enabled
                deleteBtn?.alpha = if (enabled) 1f else 0.55f
            }
        })
        deleteBtn?.alpha = 0.55f
    }
    private fun runWipe() {
        // Build 87: nothing is written back after the wipe,
        // so "semua data lokal terhapus" stays true. The
        // outcome lives in memory for the result page only;
        // riwayat hapus is empty afterwards like everything
        // else local.
        thread {
            val outcome = DataWipe.wipe(this)
            val entry = JSONObject().put("at", System.currentTimeMillis())
                .put("ok", outcome.accountsRemoved)
                .put("failed", outcome.failedSteps.size)
                .put("reason", outcome.failedSteps.joinToString(", "))
            lastDeleteResult = entry.toString()
            runOnUiThread {
                unlocked = true; stack.clear(); tab = "Pengaturan"; go("HasilHapus")
            }
        }
    }
    private fun pageDeleteResult() {
        title("Hasil hapus sebagian")
        val raw = lastDeleteResult.ifBlank { prefS("delete_result") }
        if (raw.isBlank()) {
            val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
            c.addView(icon(R.drawable.ic_warn, 24, blue)); spacer(c, 10)
            c.addView(text("Belum ada hasil hapus sebagian", 16, true, navy, Gravity.CENTER))
            secondary("Selesai", 8) { back() }; return
        }
        val o = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        val failed = o.optInt("failed")
        val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(icon(if (failed == 0) R.drawable.ic_badge_star else R.drawable.ic_warn,
            24, if (failed == 0) green else red)); spacer(c, 10)
        c.addView(text(if (failed == 0) "Semua data lokal terhapus"
            else "Sebagian data belum terhapus", 24, true, navy, Gravity.CENTER))
        spacer(c, 8)
        val cols = row(Gravity.CENTER)
        val okCol = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        okCol.addView(text(o.optInt("ok").toString(), 24, true, green, Gravity.CENTER))
        okCol.addView(text("Berhasil", 12, false, muted, Gravity.CENTER))
        cols.addView(okCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cols.addView(dividerV(48))
        val failCol = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        failCol.addView(text(failed.toString(), 24, true, red, Gravity.CENTER))
        failCol.addView(text("Gagal", 12, false, muted, Gravity.CENTER))
        cols.addView(failCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(cols)
        spacer(c, 8)
        o.optString("reason").takeIf { it.isNotBlank() }?.let {
            c.addView(text("Penyebab: $it", 16, false, navy, Gravity.CENTER))
        }
        c.addView(text(formatTime(o.optLong("at")), 12, false, muted, Gravity.CENTER))
        if (failed > 0) primary("Coba lagi", iconRes = R.drawable.ic_refresh) { go("HapusData") }
        secondary("Selesai", 8, iconRes = R.drawable.ic_badge_star) { stack.clear(); render() }
    }
    private fun pageDeleteHistory() {
        title("Riwayat hapus")
        val arr = try { JSONArray(prefS("delete_history", "[]")) }
            catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) { emptyState("Belum ada riwayat hapus",
            iconRes = R.drawable.ic_trash); return }
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            val c = card(content, 8); val r = row()
            r.addView(icon(R.drawable.ic_trash, 24, blue)); r.addView(dividerV())
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            t.addView(text("Semua data", 16, true))
            t.addView(text("${formatTime(o.optLong("at"))} · Berhasil ${o.optInt("ok")} · " +
                "Gagal ${o.optInt("failed")}" +
                o.optString("reason").takeIf { it.isNotBlank() }
                    ?.let { " · Penyebab: $it" }.orEmpty(), 12, false, muted))
            r.addView(t)
            val status = when {
                o.optInt("failed") == 0 -> "Berhasil"
                o.optInt("ok") > 0 -> "Sebagian berhasil"
                else -> "Gagal"
            }
            r.addView(pill(status, when (status) {
                "Berhasil" -> green; "Gagal" -> red; else -> blue }))
            c.addView(r)
        }
    }
    private fun pageStateGroup() {
        title("Keadaan aplikasi")
        menuCard(R.drawable.ic_heartbeat, "Keadaan aplikasi", iconTint = green) { go("Keadaan") }
        menuCard(R.drawable.ic_battery, "Data baterai") { go("Baterai") }
        menuCard(R.drawable.ic_moon, "Pemeriksaan tidur") { go("PemeriksaanTidur") }
        menuCard(R.drawable.ic_warn, "Pemeriksaan gagal") { go("PemeriksaanGagal") }
    }
    private fun infoCard(rows: List<Triple<Int, String, String>>) {
        val c = card()
        rows.forEachIndexed { i, (iconRes, k, v) ->
            if (i > 0) dividerH(c)
            val r = row()
            r.addView(icon(iconRes, 24, if (k == "Keadaan" || k == "Sesi aktif") green else blue)); r.addView(dividerV())
            r.addView(text(k, 16, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            r.addView(text(v, 16, false, navy, Gravity.END).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            })
            c.addView(r, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, appButtonHeightPx()))
        }
    }
    private fun pageAppState() {
        title("Keadaan aplikasi", backable = true); val accs = accounts()
        // Build 95: penyimpanan nyata seluruh data app
        // (files + cache + shared_prefs + WebView), bukan
        // filesDir saja yang tampil 24 byte.
        val storage = (dataDir.walkTopDown()
            .sumOf { if (it.isFile) it.length() else 0L }) +
            (getExternalFilesDir(null)?.walkTopDown()
                ?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L)
        // Versi tampil hanya nama versi (1.6.0), tanpa
        // nomor build dalam kurung di UI mana pun.
        val version = try {
            packageManager.getPackageInfo(packageName, 0)
                .versionName ?: "1.6.0"
        } catch (_: Exception) { "1.6.0" }
        infoCard(listOf(
            Triple(R.drawable.ic_heartbeat, "Keadaan", "Normal"),
            Triple(R.drawable.ic_info, "Versi", version),
            Triple(R.drawable.ic_person, "Akun tersimpan", accs.size.toString()),
            Triple(R.drawable.ic_link_chain, "Sesi aktif",
                accs.count { statusOf(it) == "Aktif" }.toString()),
            Triple(R.drawable.ic_login, "Sesi perlu login",
                accs.count { statusOf(it) == "Mati" }.toString()),
            Triple(R.drawable.ic_moon, "Akun tidur",
                accs.count { statusOf(it) == "Tidur" }.toString()),
            Triple(R.drawable.ic_database, "Penyimpanan", formatSize(storage)),
            Triple(R.drawable.ic_bell, "Notifikasi belum dibaca", unreadCount().toString()),
            Triple(R.drawable.ic_clock, "Pemeriksaan terakhir",
                prefS("last_check", "Belum diperiksa"))))
        primary("Periksa sekarang", iconRes = R.drawable.ic_refresh) {
            syncAll(); render() }
    }
    private fun pageBattery() {
        title("Data baterai")
        val bm = getSystemService(BatteryManager::class.java)
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging == true
        val pm = getSystemService(PowerManager::class.java)
        infoCard(listOf(
            Triple(R.drawable.ic_battery, "Baterai perangkat",
                if (level >= 0) "$level%" else "Belum diketahui"),
            Triple(R.drawable.ic_bolt, "Mengisi daya", if (charging) "Ya" else "Tidak"),
            Triple(R.drawable.ic_refresh, "Aktivitas latar belakang",
                if (pm?.isIgnoringBatteryOptimizations(packageName) == true)
                    "Diizinkan" else "Dibatasi perangkat"),
            Triple(R.drawable.ic_battery, "Optimasi baterai perangkat",
                if (pm?.isPowerSaveMode == true) "Aktif" else "Tidak aktif")))
        val c = card(content, 8)
        c.addView(text("Pemakaian baterai aplikasi dihitung sistem Android " +
            "dan belum tersedia untuk dibaca aplikasi.", 12, false, muted))
        primary("Buka pengaturan baterai", iconRes = R.drawable.ic_battery) {
            try { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }
    private fun recordCheckFailure(account: String, reason: String) {
        NewUiStore.add(this, "final_check_failures", JSONObject()
            .put("at", System.currentTimeMillis()).put("account", account)
            .put("reason", reason))
        notifyEvent("Pemeriksaan gagal", account, reason)
    }
    private fun pageSleepCheck() {
        title("Pemeriksaan tidur")
        val sleeping = accounts().filter { it.meta.sleeping }
        infoCard(listOf(
            Triple(R.drawable.ic_moon, "Akun tidur", sleeping.size.toString()),
            Triple(R.drawable.ic_clock, "Pemeriksaan terakhir",
                prefS("sleep_check", "Belum diperiksa")),
            Triple(R.drawable.ic_calendar, "Pemeriksaan berikutnya",
                "Mengikuti jadwal pemeriksaan")))
        sleeping.forEach { a ->
            val c = card(content, 8); val r = row(); r.addView(avatar(a, 48))
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            }
            t.addView(textRaw(displayName(a), 16, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (emailOf(a).contains("@")) t.addView(
            textRaw(emailOf(a), 12, false, muted).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            r.addView(t)
            r.addView(statusPill(statusOf(a)))
            c.addView(r)
        }
        primary("Periksa sekarang", iconRes = R.drawable.ic_refresh) {
            // Real local check: session state of every sleeping
            // account, failures recorded with reason and date.
            var failed = 0
            sleeping.forEach { a ->
                val status = AccountMetaStore.statusOf(this, a.slot)
                if (status == AccountStatus.NOT_LOGGED_IN) {
                    failed++
                    recordCheckFailure(displayName(a), "Sesi akun tidur berakhir")
                }
            }
            setPrefS("sleep_check", formatTime(System.currentTimeMillis()))
            toast(if (sleeping.isEmpty()) "Tidak ada akun tidur"
                else "Pemeriksaan selesai: ${sleeping.size - failed} sehat, $failed gagal")
            render()
        }
    }
    private fun pageFailedCheck() {
        title("Pemeriksaan gagal")
        val failures = NewUiStore.list(this, "final_check_failures")
        val relogin = accounts().filter { statusOf(it) == "Mati" }
        // Build 64: the per-account quota diagnostic records
        // (UsageDiagStore, written by every check) were never
        // shown anywhere in this UI, so a failing read was a
        // silent strip. Surface the latest failed record per
        // account here with its reason, detail and time.
        val diagFailures = accounts().mapNotNull { a ->
            val rec = UsageDiagStore.last(this, a.slot)
            if (rec != null && !rec.ok) a to rec else null
        }
        if (failures.isEmpty() && relogin.isEmpty() &&
            diagFailures.isEmpty()) {
            emptyState("Tidak ada pemeriksaan gagal", iconRes = R.drawable.ic_tray_empty)
        }
        relogin.forEach { a ->
            val c = card(content, 8); val r = row(); r.addView(avatar(a, 48))
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            }
            t.addView(textRaw(displayName(a), 16, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            t.addView(text("Sesi perlu login ulang" +
                if (a.meta.lastCheckAt > 0) " · ${formatTime(a.meta.lastCheckAt)}" else "",
                12, false, muted))
            r.addView(t); r.addView(statusPill(statusOf(a))); c.addView(r)
            c.isClickable = true
            c.setOnClickListener { go("LoginUlang", a.slot) }
        }
        diagFailures.forEach { (a, rec) ->
            val c = card(content, 8); val r = row()
            r.addView(avatar(a, 48))
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(12) }
            }
            t.addView(textRaw(displayName(a), 16, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            // Build 68: tahap email gagal terlihat apa adanya
            // (auth-check:status, profile-actions:n, preload,
            // dom) tanpa nilai cookie.
            val emailStage = rec.reason?.substringAfter("email=", "")
                ?.takeIf { it.isNotBlank() }
            t.addView(text(
                Strings.of(this).diagFailureLabel(rec.reason) +
                    (rec.detail?.let { " · $it" } ?: "") +
                    (emailStage?.let { " · email: $it" } ?: "") +
                    " · ${formatTime(rec.timeMs)}",
                12, false, muted))
            r.addView(t); c.addView(r)
        }
        failures.forEach { item ->
            val c = card(content, 8); val r = row()
            r.addView(icon(R.drawable.ic_warn, 24, red)); r.addView(dividerV())
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            t.addView(text(item.optString("account").ifBlank { "MuseSpace" }, 16, true))
            t.addView(text("${item.optString("reason")} · ${formatTime(item.optLong("at"))}",
                12, false, muted))
            r.addView(t); c.addView(r)
        }
        primary("Coba lagi", iconRes = R.drawable.ic_refresh) {
            syncAll(); toast("Pemeriksaan dijadwalkan") }
    }

    // ---------- Bantuan ----------
    private fun supportRow() {
        menuCard(R.drawable.ic_mail, "Hubungi dukungan", "email@musespace.tech") {
            try {
                startActivity(Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:email@musespace.tech")))
            } catch (_: Exception) { toast("Tidak ada aplikasi email") }
        }
    }
    /** Page 29: Pengaturan > Bantuan group. */
    private fun pageHelpGroup() {
        title("Bantuan")
        menuCard(R.drawable.ic_faq, "FAQ") { go("FAQ") }
        menuCard(R.drawable.ic_shield, "Privasi") { go("Privasi") }
        menuCard(R.drawable.ic_file, "Ketentuan") { go("Ketentuan") }
        menuCard(R.drawable.ic_info, "Tentang") { go("Tentang") }
        supportRow()
    }
    private fun faqItems() = listOf(
        "Bagaimana cara tambah akun?" to
            "Buka Akun, pilih Tambah akun, lalu masuk melalui halaman Muse resmi.",
        "Kenapa akun perlu login ulang?" to
            "Sesi akun berakhir. Buka akun itu dan login lagi melalui halaman Muse resmi.",
        "Apakah sesi login ikut cadangan?" to
            "Tidak di cadangan akun. Cadangan akun berisi akun, label, foto profil, dan pengaturan aplikasi sesuai pilihan ekspor. File sesi lama berformat .enc adalah file terpisah yang berisi cookie login terenkripsi password; siapa pun yang punya file dan passwordnya bisa memakai sesi itu, jadi jangan dibagikan.",
        "Bagaimana cara memakai PIN?" to
            "Buka Pengaturan, Keamanan, lalu buat PIN khusus app 6 digit.",
        "Bagaimana mengatur notifikasi?" to
            "Buka Pengaturan, Notifikasi. Atur per agen, per kategori, suara, getar, isi, dan jam tenang.",
        "Apa itu akun tidur?" to
            "Akun tidur tidak diperiksa di latar belakang sampai dibangunkan lagi.")
    private fun faqCards() {
        faqItems().forEachIndexed { i, (q, a) ->
            val c = card(content, 8)
            val r = row().apply {
                isClickable = true
                setOnClickListener {
                    if (faqOpen.contains(i)) faqOpen.remove(i) else faqOpen.add(i)
                    render()
                }
            }
            r.addView(icon(R.drawable.ic_help, 24, blue)); r.addView(dividerV())
            r.addView(text(q, 16, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            r.addView(icon(if (faqOpen.contains(i)) R.drawable.ic_chev_down
                else R.drawable.ic_chev, 20, blue))
            c.addView(r)
            if (faqOpen.contains(i)) {
                spacer(c, 8)
                c.addView(text(a, 16, false, navy))
            }
        }
    }
    private fun pageFaq() {
        title("FAQ")
        faqCards()
    }
    private fun pageReleaseNotes() {
        title("Catatan Rilis")
        val en = SettingsPrefs.language(this) == SettingsPrefs.LANG_EN
        val c = card()
        val head = row()
        head.addView(text("1.6.0", 24, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        head.addView(pill(if (en) "Latest" else "Terbaru", blue))
        c.addView(head); spacer(c, 8)
        val bullets = if (en) listOf(
            "Backup can include sessions, import signs in right away",
            "Edit account name and email from the account card",
            "Token usage summary shows the measured figure for this week and month",
            "Account summary with soft icons and centered numbers in line",
            "New Dashboard, Accounts, Backup, and Settings design",
            "Up to 1000 accounts in one app",
            "Token usage statistics from real local history",
            "Reset dates on the dashboard and schedule page",
            "Per-agent and per-category notifications with quiet hours",
            "App PIN, delete-all data, and app state checks",
            "Selectable backup contents with password and file management",
            "Old 1.5.36 backups can still be imported")
        else listOf(
            "Cadangan bisa sertakan sesi, impor langsung hidup",
            "Edit nama dan email akun dari kartu akun",
            "Ringkasan pemakaian token tampil angka terukur minggu dan bulan ini",
            "Ringkasan Akun berikon lembut, angka rata tengah segaris",
            "Design baru Dashboard, Akun, Cadangan, dan Pengaturan",
            "Sampai 1000 akun dalam satu aplikasi",
            "Statistik pemakaian token dari riwayat lokal nyata",
            "Tanggal reset di dashboard dan halaman jadwal",
            "Notifikasi per agen dan per kategori dengan jam tenang",
            "PIN khusus app, hapus semua data, dan pemeriksaan keadaan aplikasi",
            "Pilihan isi cadangan dengan password dan kelola file cadangan",
            "Backup lama 1.5.36 tetap bisa diimpor")
        bullets.forEach { c.addView(text("• $it", 16, false, navy)) }
        val old = card(content, 8)
        old.addView(text("1.5.36", 16, true))
        old.addView(text(if (en) "Previous version" else "Versi sebelumnya",
            12, false, muted))
    }
    private fun privacySections() = listOf(
        "Data di perangkat" to
            "Data akun, label, email, foto profil, dan pengaturan tersimpan di perangkat ini. PIN tersimpan sebagai hash, bukan teks asli.",
        "Layanan Muse" to
            "Halaman akun dimuat dari muse.ai di dalam WebView. Data yang kamu kirim di halaman itu, termasuk isi chat dan data login, diproses oleh layanan Muse sesuai ketentuan Muse, sama seperti membuka muse.ai di browser.",
        "Notifikasi" to
            "Notifikasi dibuat di perangkat ini dari hasil pemeriksaan akun. Isi notifikasi bisa diatur atau disembunyikan di Pengaturan, Notifikasi.",
        "Cadangan" to
            "Sesi login hanya ikut diekspor kalau kamu mencentang Sertakan sesi, dan file itu selalu terenkripsi password cadangan. File cadangan yang kamu ekspor atau bagikan berada di luar aplikasi, misalnya di folder Downloads, dan tidak ikut terhapus saat data aplikasi dihapus. Cadangan berpassword melindungi isi cadangan. File berisi sesi perlakukan seperti password dan jangan dibagikan.",
        "Kamera dan mikrofon" to
            "Izin kamera dan mikrofon hanya diminta saat halaman Muse membutuhkannya, misalnya mode suara, dan hanya dipakai setelah kamu mengizinkannya.",
        "Penghapusan" to
            "Hapus semua data menghapus data lokal MuseSpace di perangkat ini, termasuk akun, sesi, PIN, dan riwayat. File cadangan di luar aplikasi, misalnya di Downloads, tidak ikut terhapus.",
        "Dukungan" to
            "Pertanyaan soal privasi bisa dikirim ke email@musespace.tech.")
    private fun termsSections() = listOf(
        "Penggunaan" to
            "MuseSpace dipakai untuk mengelola akun Muse milik sendiri.",
        "Tanggung jawab" to
            "Pengguna bertanggung jawab atas akun dan cadangannya. Jangan membagikan password cadangan.",
        "Perubahan layanan" to
            "Layanan dan fitur dapat berubah mengikuti layanan Muse.")
    private fun pageInfo(titleText: String, sections: List<Pair<String, String>>) {
        title(titleText)
        sections.forEach { (heading, body) ->
            val c = card(content, 8)
            c.addView(text(heading, 16, true)); spacer(c, 4)
            c.addView(text(body, 12, false, muted))
        }
    }
    private fun pageOpenSource() {
        title("Sumber Terbuka")
        val items = listOf(
            "AndroidX AppCompat 1.7.0" to "Apache License 2.0",
            "AndroidX Activity 1.9.0" to "Apache License 2.0",
            "AndroidX Core" to "Apache License 2.0",
            "AndroidX SwipeRefreshLayout 1.1.0" to "Apache License 2.0",
            "Kotlin Standard Library" to "Apache License 2.0",
            "Manrope" to "SIL Open Font License 1.1")
        items.forEach { (name, license) ->
            val c = card(content, 8); val r = row()
            r.addView(icon(R.drawable.ic_code, 24, blue)); r.addView(dividerV())
            val t = col().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            t.addView(text(name, 16, true))
            t.addView(text(license, 12, false, muted)); r.addView(t); c.addView(r)
        }
        val note = card(content, 8)
        note.addView(text("Apache License 2.0 mengizinkan penggunaan, penyalinan, " +
            "dan pengubahan dengan menyertakan pemberitahuan lisensi dan hak cipta. " +
            "Manrope memakai SIL Open Font License 1.1.", 12, false, muted))
    }
    private fun pageAbout() {
        title("Tentang")
        val c = card(); c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)) })
        spacer(c, 8)
        c.addView(text("MuseSpace", 24, true, navy, Gravity.CENTER))
        spacer(c, 6)
        c.addView(pill("Versi 1.6.0", blue), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL })
        spacer(c, 8)
        c.addView(text("email@musespace.tech", 16, true, blue, Gravity.CENTER).apply {
            isClickable = true
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:email@musespace.tech")))
                } catch (_: Exception) { toast("Tidak ada aplikasi email") }
            }
        })
        menuCard(R.drawable.ic_file, "Catatan Rilis") { go("CatatanRilis") }
        menuCard(R.drawable.ic_code, "Sumber Terbuka") { go("SumberTerbuka") }
    }
}
