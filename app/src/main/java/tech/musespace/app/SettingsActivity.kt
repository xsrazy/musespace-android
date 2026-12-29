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

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.Layout
import android.text.method.PasswordTransformationMethod
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * The MuseSpace settings screen. Since v1.5.6 the grouped cards
 * are gone: the profile header stays on top and every setting
 * below it is its own separate bar, one line each, with a plain
 * line icon (no tile), a single-line label, and its control on
 * the right (a pill switch, or the current value plus a chevron,
 * or just a chevron). The order is the approved one: App Lock,
 * Notifications, New Message Check, Auto Sleep, Account Backup,
 * Theme, Language, Help, FAQ, Privacy Policy, Terms of Service,
 * Open Source, Changelog, About, Delete All Data. The Text Size
 * row was removed in v1.5.27 and the scale locked to Small.
 * Every function is persisted in SharedPreferences via
 * [SettingsPrefs]; choices that used to expand inline now open a
 * small single-choice dialog, the theme applies immediately
 * through AppCompatDelegate, export/import move the account list
 * as JSON through the system file picker, and the red bar wipes
 * every account together with its session.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var palette: Palette
    private var scale = 1f

    /** Accent the screen was built with; a change made on the
     *  Theme page rebuilds the screen on return (v1.5.17). */
    private var builtAccent: String = ""

    /** Copy for the language picked on this screen. */
    private val s: Strings get() = Strings.of(this)
    private lateinit var container: LinearLayout

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeExport(uri)
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openImportPage(uri)
        }

    /**
     * The session import picker (v1.5.35): the picked .enc
     * file is read as text and handed to the password
     * sheet; nothing is decrypted before the password.
     */
    private val sessionImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readSessionImportFile(uri)
        }

    /** The "Ekspor terakhir" value of the open backup dialog, refreshed after an export. */
    private var sessionLastValue: TextView? = null
    /** The small stamp line under "Ekspor terakhir" (v1.5.36). */
    private var sessionLastSubValue: TextView? = null
    /** The reminder note under the interval row (v1.5.36),
     *  refreshed when the interval changes. */
    private var sessionReminderNoteValue: TextView? = null

    /** The merge import page (v1.5.17): a successful import
     *  closes Settings too, so the dashboard behind it is the
     *  first thing the user sees with the new list. */
    private val importPageLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) finish()
        }

    /** The app-lock pill switch, driven by the credential flow. */
    private lateinit var lockSwitch: PillSwitch

    private val lockConfirmLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                SettingsPrefs.setAppLock(this, true)
                if (::lockSwitch.isInitialized) lockSwitch.setChecked(true)
                toast(s.toastLockOn)
            } else {
                if (::lockSwitch.isInitialized) lockSwitch.setChecked(false)
                toast(s.toastLockNotOn)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        palette = Palette.of(this)
        // Dark status bar icons in light mode (v1.5.26), same
        // rule as the dashboard: the settings background is
        // light, so the time and system icons stay readable.
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night
        scale = SettingsPrefs.textScale(this)
        builtAccent = SettingsPrefs.accent(this)
        buildUi()
        // v1.5.36: the session reminder notification opens
        // straight into the backup dialog.
        if (intent.getBooleanExtra(EXTRA_OPEN_BACKUP, false)) {
            container.post { showBackup() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::container.isInitialized &&
            SettingsPrefs.accent(this) != builtAccent
        ) {
            recreate()
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), 0)
        }
        val back = FrameLayout(this).apply {
            background = GradientDrawableOval()
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            onTap { finish() }
        }
        val backIcon = Ui.icon(this, R.drawable.ic_back, palette.gearIcon, 18)
        backIcon.layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        back.addView(backIcon)
        header.addView(back)
        header.addView(TextView(this).apply {
            text = s.settingsTitle
            textSize = ts(19f)
            typeface = Fonts.extraBold(this@SettingsActivity)
            setTextColor(palette.text)
            setPadding(dp(12), 0, 0, 0)
            naturalText()
        })
        root.addView(header)

        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(40))
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            addView(container)
        }
        root.addView(scroll)
        Ui.applySystemBarInsets(root)
        setContentView(root)
        buildRows()
    }

    private fun GradientDrawableOval() = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor(palette.card)
        setStroke(dp(1), palette.border)
    }

    private fun buildRows() {
        // The profile header card on top, then the twelve bars
        // in the approved order. Every bar comes out of the one
        // bar() builder, so heights, radius and columns are the
        // same everywhere; the explanations that used to sit
        // under the labels now live inside the dialogs the bars
        // open.
        container.addView(profileCard())

        // 1. App lock: switch, gated by the device credential flow.
        container.addView(lockBar())
        // 2. Notifications: opens the notifications page (the
        // master switch plus, since v1.5.16, the quota alerts
        // switch).
        container.addView(pageBar(
            R.drawable.ic_bell, s.notifyTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { showNotifications() })
        // 3. New message check: current value, choice dialog.
        container.addView(freqBar())
        // 4. Auto sleep: switch.
        container.addView(switchBar(
            R.drawable.ic_moon, s.autoSleepTitle,
            SettingsPrefs.isAutoSleep(this),
        ) { SettingsPrefs.setAutoSleep(this, it) })
        // 5. Account backup: opens the export/import dialog.
        container.addView(pageBar(
            R.drawable.ic_upload, s.backupTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { showBackup() })
        // 6-7. Appearance and language choices.
        container.addView(themeBar())
        container.addView(languageBar())
        // 9-15. Info pages: full pages since v1.5.17 (the
        // dialogs they used to open are gone).
        container.addView(pageBar(
            R.drawable.ic_help, s.helpTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_HELP) })
        container.addView(pageBar(
            R.drawable.ic_faq, s.faqTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_FAQ) })
        container.addView(pageBar(
            R.drawable.ic_shield, s.privacyTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_PRIVACY) })
        container.addView(pageBar(
            R.drawable.ic_file, s.termsTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_TERMS) })
        container.addView(pageBar(
            R.drawable.ic_code, s.openSourceTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_OPENSOURCE) })
        container.addView(pageBar(
            R.drawable.ic_refresh, s.changelogTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_CHANGELOG) })
        container.addView(pageBar(
            R.drawable.ic_info, s.aboutTitle,
            palette.iconBlue, palette.text, chevron = true,
        ) { openPage(InfoPageActivity.KIND_ABOUT) })
        // 16. Delete all data: red icon and label, no chevron,
        // same confirmation flow as before.
        container.addView(pageBar(
            R.drawable.ic_trash, s.deleteAllTitle,
            DELETE_RED, DELETE_RED, chevron = false,
        ) { confirmDeleteAll() })
    }

    // ------------------------------------------------------------ bar types

    /**
     * The screen's text discipline: every label and value is
     * left-aligned with natural word spacing. Justification is
     * never used anywhere on this screen; the mode is pinned off
     * explicitly so no style can stretch the words apart again.
     */
    private fun TextView.naturalText() {
        textAlignment = View.TEXT_ALIGNMENT_TEXT_START
        justificationMode = Layout.JUSTIFICATION_MODE_NONE
    }

    /**
     * One settings bar: card surface with a 16dp radius and the
     * palette hairline border, BAR_HEIGHT tall, the icon plain
     * (no tile) in its 24dp column, a single-line label, and the
     * trailing control. Every bar on the screen is built here.
     */
    private fun bar(
        iconRes: Int,
        iconColor: Int,
        title: String,
        titleColor: Int,
        trailing: View?,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.cardDrawable(this@SettingsActivity, 16f)
            setPadding(dp(BAR_PAD_H), 0, dp(BAR_PAD_H), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(BAR_HEIGHT),
            ).apply { setMargins(0, 0, 0, dp(BAR_GAP)) }
        }
        val iconBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(ICON_COL), ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val icon = Ui.icon(this, iconRes, iconColor, 21)
        icon.layoutParams = FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER)
        iconBox.addView(icon)
        row.addView(iconBox)
        row.addView(TextView(this).apply {
            text = title
            textSize = ts(15.5f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(titleColor)
            isSingleLine = true
            setPadding(dp(ICON_GAP), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            naturalText()
        })
        if (trailing != null) row.addView(trailing)
        return row
    }

    /** A pure on/off bar: label and a blue pill switch. */
    private fun switchBar(
        iconRes: Int,
        title: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): View {
        val toggle = PillSwitch(this).apply {
            setChecked(checked, animate = false)
            onToggle = { want ->
                setChecked(want)
                onChange(want)
            }
        }
        return bar(iconRes, palette.iconBlue, title, palette.text, toggle)
    }

    /**
     * The app-lock bar: turning it ON first asks the user to
     * confirm their device credential (PIN/pattern/fingerprint,
     * whatever the phone uses). The switch only flips on when
     * that confirmation succeeds; without any device lock the
     * user is told to set one first and the lock stays off.
     */
    private fun lockBar(): View {
        lockSwitch = PillSwitch(this).apply {
            setChecked(SettingsPrefs.isAppLock(this@SettingsActivity), animate = false)
            onToggle = { want ->
                if (want) {
                    requestEnableLock()
                } else {
                    SettingsPrefs.setAppLock(this@SettingsActivity, false)
                    setChecked(false)
                }
            }
        }
        return bar(
            R.drawable.ic_lock, palette.iconBlue,
            s.lockRowTitle, palette.text, lockSwitch,
        )
    }

    private fun requestEnableLock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            toast(s.toastSetDeviceLock)
            if (::lockSwitch.isInitialized) lockSwitch.setChecked(false)
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            s.lockEnableTitle,
            s.lockEnableSubtitle,
        )
        if (intent == null) {
            toast(s.toastLockUnavailable)
            if (::lockSwitch.isInitialized) lockSwitch.setChecked(false)
            return
        }
        try {
            lockConfirmLauncher.launch(intent)
        } catch (_: Exception) {
            if (::lockSwitch.isInitialized) lockSwitch.setChecked(false)
            toast(s.toastLockNotOn)
        }
    }

    /**
     * A choice bar: the current value in muted text plus a
     * chevron on the right. Tapping anywhere on the bar runs
     * [onClick], which opens the choice dialog and hands it the
     * value view so the picked value shows on the bar at once.
     */
    private fun valueBar(
        iconRes: Int,
        title: String,
        value: String,
        onClick: (TextView) -> Unit,
    ): View {
        val valueView = TextView(this).apply {
            text = value
            textSize = ts(14f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            isSingleLine = true
            naturalText()
        }
        val trailing = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(valueView)
            val chevron = Ui.icon(
                this@SettingsActivity, R.drawable.ic_chev, palette.ringGray, 19,
            )
            chevron.layoutParams = LinearLayout.LayoutParams(dp(19), dp(19))
                .apply { setMargins(dp(6), 0, 0, 0) }
            addView(chevron)
        }
        val row = bar(iconRes, palette.iconBlue, title, palette.text, trailing)
        row.onTap { onClick(valueView) }
        return row
    }

    /** A page bar: label plus a chevron (or nothing), tap opens. */
    private fun pageBar(
        iconRes: Int,
        title: String,
        iconColor: Int,
        titleColor: Int,
        chevron: Boolean,
        onClick: () -> Unit,
    ): View {
        val trailing = if (chevron) {
            Ui.icon(this, R.drawable.ic_chev, palette.ringGray, 19)
        } else {
            null
        }
        val row = bar(iconRes, iconColor, title, titleColor, trailing)
        row.onTap { onClick() }
        return row
    }

    // --------------------------------------------------------- choice bars

    private fun freqBar(): View = valueBar(
        R.drawable.ic_refresh, s.freqTitle,
        freqLabel(SettingsPrefs.checkFreq(this)),
    ) { valueView ->
        showChoiceDialog(
            title = s.freqTitle,
            message = s.freqSub,
            options = listOf(
                SettingsPrefs.FREQ_OFTEN to s.freqOften,
                SettingsPrefs.FREQ_NORMAL to s.freqNormal,
                SettingsPrefs.FREQ_LOW to s.freqBatterySaver,
            ),
            selected = SettingsPrefs.checkFreq(this),
            titleChip = dialogTitleChip(R.drawable.ic_refresh),
            chipFor = { value, isSel ->
                dialogIconChip(
                    when (value) {
                        SettingsPrefs.FREQ_OFTEN -> R.drawable.ic_bolt
                        SettingsPrefs.FREQ_LOW -> R.drawable.ic_battery
                        else -> R.drawable.ic_refresh
                    },
                    isSel,
                )
            },
        ) { value ->
            SettingsPrefs.setCheckFreq(this, value)
            UnreadScheduler.scheduleAll(this)
            valueView.text = freqLabel(value)
        }
    }

    private fun freqLabel(value: String): String = when (value) {
        SettingsPrefs.FREQ_OFTEN -> s.freqOften
        SettingsPrefs.FREQ_LOW -> s.freqBatterySaver
        else -> s.freqNormal
    }

    /** Opens one of the full settings pages (v1.5.17). */
    private fun openPage(kind: String) {
        val intent = android.content.Intent(this, InfoPageActivity::class.java)
            .putExtra(InfoPageActivity.EXTRA_KIND, kind)
        startActivity(intent)
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
    }

    /** The Theme bar (v1.5.17): shows the current mode like
     *  the other value bars, but opens the full Theme page
     *  (mode choices, accent colour, live preview) instead of
     *  the old choice dialog. */
    private fun themeBar(): View = valueBar(
        R.drawable.ic_sun, s.themeTitle,
        themeLabel(SettingsPrefs.theme(this)),
    ) { openPage(InfoPageActivity.KIND_THEME) }

    private fun themeLabel(value: String): String = when (value) {
        SettingsPrefs.THEME_LIGHT -> s.themeLight
        SettingsPrefs.THEME_DARK -> s.themeDark
        else -> s.themeSystem
    }

    private fun languageBar(): View = valueBar(
        R.drawable.ic_globe, s.languageTitle,
        languageLabel(SettingsPrefs.language(this)),
    ) {
        showChoiceDialog(
            title = s.languageTitle,
            message = null,
            options = listOf(
                SettingsPrefs.LANG_ID to s.langIndonesian,
                SettingsPrefs.LANG_EN to s.langEnglish,
            ),
            selected = SettingsPrefs.language(this),
            titleChip = dialogTitleChip(R.drawable.ic_globe),
            chipFor = { value, isSel ->
                dialogLetterChip(
                    if (value == SettingsPrefs.LANG_EN) "EN" else "ID",
                    11f, isSel,
                )
            },
        ) { value ->
            SettingsPrefs.setLanguage(this, value)
            // Rebuild the screen in the newly picked language.
            recreate()
        }
    }

    private fun languageLabel(value: String): String =
        if (value == SettingsPrefs.LANG_EN) s.langEnglish else s.langIndonesian

    /**
     * Single-choice dialog for the value bars: the options as
     * tappable rows (the current one tinted, with a blue dot),
     * under the themed dialog's title and optional explanation.
     * Picking a row closes the dialog and reports the value.
     * Since v1.5.18 the Language and New Message Check dialogs
     * also carry an icon chip beside the title and one beside
     * every option ([titleChip], [chipFor]). The Text Size
     * dialog went away with its row in v1.5.27.
     */
    private fun showChoiceDialog(
        title: String,
        message: String?,
        options: List<Pair<String, String>>,
        selected: String,
        titleChip: View? = null,
        chipFor: ((String, Boolean) -> View?)? = null,
        onSelect: (String) -> Unit,
    ) {
        lateinit var handle: ThemedDialogs.Handle
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        options.forEach { (value, label) ->
            val isSel = value == selected
            list.addView(choiceRow(label, isSel, chipFor?.invoke(value, isSel)) {
                handle.dismiss()
                onSelect(value)
            })
        }
        handle = ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = title,
            message = message,
            messageCentered = false,
            content = list,
            primaryLabel = s.closeLabel,
            titleChip = titleChip,
            onPrimary = {},
        )
    }

    /** The 40dp tinted chip beside an icon dialog's title. */
    private fun dialogTitleChip(iconRes: Int): View =
        FrameLayout(this).apply {
            background = Ui.rounded(palette.iconBoxBg, 12f, this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(iconRes)
                setColorFilter(palette.accent)
                layoutParams = FrameLayout.LayoutParams(dp(21), dp(21)).apply {
                    gravity = Gravity.CENTER
                }
            })
        }

    /** The 30dp chip beside a choice row, holding an icon. */
    private fun dialogIconChip(iconRes: Int, selected: Boolean): View =
        FrameLayout(this).apply {
            background = Ui.rounded(
                if (selected) palette.card else palette.iconBoxBg,
                9f, this@SettingsActivity,
            )
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(iconRes)
                setColorFilter(palette.accent)
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16)).apply {
                    gravity = Gravity.CENTER
                }
            })
        }

    /** The 30dp chip beside a choice row, holding letters
     *  (the language codes, the text size A's). */
    private fun dialogLetterChip(
        text: String,
        sizeSp: Float,
        selected: Boolean,
    ): View = TextView(this).apply {
        this.text = text
        textSize = ts(sizeSp)
        typeface = Fonts.semiBold(this@SettingsActivity)
        setTextColor(palette.accent)
        gravity = Gravity.CENTER
        background = Ui.rounded(
            if (selected) palette.card else palette.iconBoxBg,
            9f, this@SettingsActivity,
        )
        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
    }

    private fun choiceRow(
        label: String,
        selected: Boolean,
        chip: View? = null,
        onClick: () -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (selected) {
                background = Ui.rounded(palette.iconBoxBg, 12f, this@SettingsActivity)
            }
            if (chip != null) {
                setPadding(dp(10), dp(10), dp(14), dp(10))
            } else {
                setPadding(dp(14), dp(13), dp(14), dp(13))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(6)) }
            onTap { onClick() }
        }
        if (chip != null) {
            row.addView(chip)
        }
        row.addView(TextView(this).apply {
            text = label
            textSize = ts(15f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(if (selected) palette.iconBlue else palette.text)
            if (chip != null) setPadding(dp(11), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            naturalText()
        })
        if (selected) {
            row.addView(Ui.checkCircle(this, palette, 20))
        }
        return row
    }

    // ------------------------------------------------------------- profile

    /**
     * Profile-style header card: the app logo, the app name and
     * how many accounts are stored. App facts only - no personal
     * data is invented for this header. The logo artwork itself
     * is the shipped asset, untouched. Radius 16 like the bars.
     */
    private fun profileCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.cardDrawable(this@SettingsActivity, 16f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(18)) }
        }
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, 0, 0)
        }
        texts.addView(TextView(this).apply {
            text = "MuseSpace"
            textSize = ts(17f)
            typeface = Fonts.extraBold(this@SettingsActivity)
            setTextColor(palette.text)
            letterSpacing = -0.02f
            naturalText()
        })
        texts.addView(TextView(this).apply {
            text = s.storedAccounts(AccountStore.load(this@SettingsActivity).size)
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(2), 0, 0)
            naturalText()
        })
        card.addView(texts)
        return card
    }

    private fun actionButton(
        iconRes: Int,
        label: String,
        bg: Int,
        fg: Int,
        iconColor: Int,
        onClick: () -> Unit,
    ): View {
        val button = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(bg, 14f, this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(0, dp(47), 1f)
            onTap { onClick() }
        }
        button.addView(Ui.icon(this, iconRes, iconColor, 17))
        button.addView(TextView(this).apply {
            text = label
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(fg)
            setPadding(dp(8), 0, 0, 0)
            naturalText()
        })
        return button
    }

    // -------------------------------------------------------------- actions

    /**
     * One row inside a settings dialog page (v1.5.16): a
     * tinted rounded row with a single-line label and its
     * control on the right, the shape the approved Auto
     * Backup mockup page uses, drawn inside the dialog family
     * the app already has.
     */
    private fun dialogRow(label: String, trailing: View?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(palette.iconBoxBg, 14f, this@SettingsActivity)
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52),
            ).apply { setMargins(0, 0, 0, dp(8)) }
        }
        row.addView(TextView(this).apply {
            text = label
            textSize = ts(15f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(palette.text)
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            naturalText()
        })
        if (trailing != null) row.addView(trailing)
        return row
    }

    /** A muted value text for the right side of a dialog row. */
    private fun dialogValueView(value: String): TextView = TextView(this).apply {
        text = value
        textSize = ts(14f)
        typeface = Fonts.regular(this@SettingsActivity)
        setTextColor(palette.textSecondary)
        isSingleLine = true
        naturalText()
    }

    /** A dialog row carrying a pill switch. */
    private fun dialogSwitchRow(
        label: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): View {
        val toggle = PillSwitch(this).apply {
            setChecked(checked, animate = false)
            onToggle = { want ->
                setChecked(want)
                onChange(want)
            }
        }
        return dialogRow(label, toggle)
    }

    /**
     * The Notifications page (v1.5.16): the master reply
     * notification switch that used to sit on the settings
     * bar itself, the new quota alerts switch under it, and
     * the hint line from the approved mockup saying when the
     * quota alerts fire.
     */
    private fun showNotifications() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(dialogSwitchRow(
            s.notifyTitle, SettingsPrefs.isNotifyDone(this),
        ) { SettingsPrefs.setNotifyDone(this, it) })
        column.addView(dialogSwitchRow(
            s.quotaAlertsTitle, SettingsPrefs.isQuotaAlerts(this),
        ) { SettingsPrefs.setQuotaAlerts(this, it) })
        val hint = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(palette.iconBoxBg, 14f, this@SettingsActivity)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(4), 0, 0) }
        }
        hint.addView(Ui.icon(this, R.drawable.ic_bell, palette.iconBlue, 18))
        hint.addView(TextView(this).apply {
            text = s.quotaAlertsHint
            textSize = ts(13f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            naturalText()
        })
        column.addView(hint)
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.notifyTitle,
            message = s.notifySub,
            messageCentered = false,
            content = column,
            primaryLabel = s.closeLabel,
            onPrimary = {},
        )
    }

    private fun autoBackupFreqLabel(value: String): String =
        if (value == SettingsPrefs.AB_FREQ_DAILY) {
            s.autoBackupFreqDaily
        } else {
            s.autoBackupFreqWeekly
        }

    /** The "Last backup" value: the stamp in the app language
     *  (month names follow the app, not the device), or the
     *  never label when no backup ever ran. */
    private fun autoBackupLastLabel(): String {
        val at = SettingsPrefs.autoBackupLastAt(this)
        if (at <= 0L) return s.autoBackupNever
        return java.text.SimpleDateFormat(
            "d MMM, HH:mm",
            if (s.english) {
                java.util.Locale.US
            } else {
                java.util.Locale("id", "ID")
            },
        ).format(java.util.Date(at))
    }

    /** The "Ekspor terakhir" age value (v1.5.36): how long
     *  ago the last session export ran, or the never label. */
    private fun sessionExportLastAgeLabel(): String {
        val at = SettingsPrefs.sessionExportLastAt(this)
        if (at <= 0L) return s.autoBackupNever
        val days = (System.currentTimeMillis() - at) / 86_400_000L
        return s.sessionExportAge(days.coerceAtLeast(0L))
    }

    /** The small line under "Ekspor terakhir" (v1.5.36): the
     *  stamp plus how many sessions that export saved. */
    private fun sessionExportLastSubLabel(): String {
        val at = SettingsPrefs.sessionExportLastAt(this)
        if (at <= 0L) return ""
        val count = SettingsPrefs.sessionExportLastCount(this)
        return if (count > 0) {
            "${formatStamp(at)} • ${s.sessionExportCountText(count)}"
        } else {
            formatStamp(at)
        }
    }

    /** A stamp in the app language, for a result sheet. */
    private fun formatStamp(at: Long): String =
        java.text.SimpleDateFormat(
            "d MMM, HH:mm",
            if (s.english) {
                java.util.Locale.US
            } else {
                java.util.Locale("id", "ID")
            },
        ).format(java.util.Date(at))

    /** The small-caps section label of the session section, with a NEW pill. */
    private fun sessionSectionLabel(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(this).apply {
            text = s.sessionSectionTitle.uppercase()
            textSize = ts(11f)
            typeface = Fonts.bold(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            letterSpacing = 0.08f
            naturalText()
        })
        val pillBg = (palette.accent and 0x00FFFFFF) or 0x24000000
        row.addView(TextView(this).apply {
            text = if (s.english) "NEW" else "BARU"
            textSize = ts(11f)
            typeface = Fonts.bold(this@SettingsActivity)
            setTextColor(palette.accent)
            background = Ui.rounded(pillBg, 99f, this@SettingsActivity)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(8), 0, 0, 0) }
            naturalText()
        })
        return row
    }

    // ------------------------------------------------- session backup (v1.5.35)

    /** Reads a picked .enc file and opens the password sheet for it. */
    private fun readSessionImportFile(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("empty")
            // Fail fast on a file that is not a session
            // backup at all, instead of asking for a password
            // for it.
            val envelope = JSONObject(text)
            if (envelope.optString("format", "") != SessionCrypto.FORMAT ||
                envelope.optInt("version", 0) != SessionCrypto.VERSION
            ) {
                throw IllegalStateException("not a session file")
            }
            showSessionPasswordDialog(isExport = false, envelopeText = text)
        } catch (_: Exception) {
            toast(s.sessionFileInvalid)
        }
    }

    /**
     * The password sheet (mockup s2 for export, s4 top for
     * import). ThemedDialogs dismisses on the primary tap,
     * so a failed validation toasts and re-opens the sheet.
     */
    private fun showSessionPasswordDialog(isExport: Boolean, envelopeText: String?) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(TextView(this).apply {
            text = s.sessionPasswordLabel
            textSize = ts(13f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(palette.text)
            setPadding(0, 0, 0, dp(6))
            naturalText()
        })
        val first = ThemedDialogs.input(this, palette, scale, s.sessionPasswordLabel).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        column.addView(first)
        var second: EditText? = null
        if (isExport) {
            column.addView(TextView(this).apply {
                text = s.sessionPasswordHint
                textSize = ts(12f)
                typeface = Fonts.regular(this@SettingsActivity)
                setTextColor(palette.textSecondary)
                setPadding(0, dp(6), 0, dp(12))
                naturalText()
            })
            column.addView(TextView(this).apply {
                text = s.sessionPasswordRepeatLabel
                textSize = ts(13f)
                typeface = Fonts.semiBold(this@SettingsActivity)
                setTextColor(palette.text)
                setPadding(0, 0, 0, dp(6))
                naturalText()
            })
            second = ThemedDialogs.input(this, palette, scale, s.sessionPasswordRepeatLabel).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                transformationMethod = PasswordTransformationMethod.getInstance()
            }
            column.addView(second)
            val warn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(palette.iconBoxBg, 14f, this@SettingsActivity)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(12), 0, 0) }
            }
            warn.addView(TextView(this).apply {
                text = s.sessionPasswordWarning
                textSize = ts(12.5f)
                typeface = Fonts.regular(this@SettingsActivity)
                setTextColor(Palette.rgb(0xF5, 0xB5, 0x44))
                setLineSpacing(0f, 1.5f)
                naturalText()
            })
            column.addView(warn)
        }
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.sessionPasswordTitle,
            message = if (isExport) s.sessionPasswordExportMessage else s.sessionPasswordImportMessage,
            messageCentered = false,
            content = column,
            primaryLabel = if (isExport) s.sessionContinueExportLabel else s.sessionOpenImportLabel,
            secondaryLabel = s.cancel,
            onPrimary = {
                val password = first.text.toString()
                if (password.length < 8) {
                    toast(s.sessionPasswordTooShort)
                    showSessionPasswordDialog(isExport, envelopeText)
                    return@show
                }
                if (isExport) {
                    if (password != second?.text.toString()) {
                        toast(s.sessionPasswordMismatch)
                        showSessionPasswordDialog(isExport, envelopeText)
                        return@show
                    }
                    runSessionExport(password)
                } else {
                    runSessionImport(envelopeText ?: "", password)
                }
            },
        )
    }

    /** A progress dialog with a live status line and a cancel button. */
    private fun showSessionProgressDialog(
        onCancel: () -> Unit,
    ): Pair<ThemedDialogs.Handle, TextView> {
        val statusView = TextView(this).apply {
            text = ""
            textSize = ts(14f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            setPadding(0, dp(4), 0, dp(10))
            naturalText()
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(statusView)
            addView(bar)
        }
        val handle = ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.sessionSectionTitle,
            content = content,
            primaryLabel = s.cancel,
            onPrimary = { onCancel() },
        )
        return handle to statusView
    }

    /** Runs an export on a worker thread and shows its result sheet. */
    private fun runSessionExport(password: String) {
        val cancelled = AtomicBoolean(false)
        val (handle, statusView) = showSessionProgressDialog { cancelled.set(true) }
        Thread {
            val outcome = try {
                SessionBackup.exportSessions(this@SettingsActivity, password, cancelled) { done, total, status ->
                    runOnUiThread {
                        statusView.text = "$status\n${s.sessionProgress(done, total)}"
                    }
                }
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                try {
                    handle.dismiss()
                } catch (_: Exception) {
                }
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (cancelled.get()) return@runOnUiThread
                if (outcome == null) {
                    toast(s.sessionExportFailed)
                    return@runOnUiThread
                }
                sessionLastValue?.text = sessionExportLastAgeLabel()
                sessionLastSubValue?.text = sessionExportLastSubLabel()
                showSessionExportResult(outcome)
            }
        }.start()
    }

    /** Runs an import on a worker thread and shows its result sheet. */
    private fun runSessionImport(envelopeText: String, password: String) {
        val cancelled = AtomicBoolean(false)
        val snapshot = ImportSnapshot.capture(this)
        val (handle, statusView) = showSessionProgressDialog { cancelled.set(true) }
        Thread {
            var outcome: SessionImportOutcome? = null
            var wrongPassword = false
            var badFile = false
            try {
                SessionBackup.peekImport(
                    this@SettingsActivity, envelopeText, password,
                )
                RefreshCoordinator.beginSuccessfulImport(this@SettingsActivity)
                outcome = SessionBackup.importSessions(
                    this@SettingsActivity, envelopeText, password, cancelled,
                ) { done, total, status ->
                    runOnUiThread {
                        statusView.text = "$status\n${s.sessionProgress(done, total)}"
                    }
                }
            } catch (_: SessionCrypto.WrongPassword) {
                wrongPassword = true
            } catch (_: SessionCrypto.BadFile) {
                badFile = true
            } catch (_: Exception) {
                outcome = null
            }
            runOnUiThread {
                try {
                    handle.dismiss()
                } catch (_: Exception) {
                }
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (cancelled.get()) return@runOnUiThread
                if (wrongPassword || badFile || outcome == null) {
                    snapshot.restore(this@SettingsActivity)
                }
                // Build 68: jalur import lama juga menulis
                // Hasil terakhir UI baru; sebelumnya import
                // selesai tanpa memperbarui kartu Cadangan.
                val stamp = java.text.SimpleDateFormat(
                    "d MMM yyyy HH.mm", java.util.Locale("in", "ID"))
                    .apply { timeZone = java.util.TimeZone
                        .getTimeZone("Asia/Jakarta") }
                    .format(java.util.Date()) + " WIB"
                when {
                    wrongPassword -> {
                        NewUiStore.setStr(this@SettingsActivity,
                            "final_last_backup",
                            "Gagal impor sesi · Password salah · $stamp")
                        toast(s.sessionPasswordWrong)
                        showSessionPasswordDialog(isExport = false, envelopeText = envelopeText)
                    }
                    badFile -> {
                        NewUiStore.setStr(this@SettingsActivity,
                            "final_last_backup",
                            "Gagal impor sesi · File tidak valid · $stamp")
                        toast(s.sessionFileInvalid)
                    }
                    outcome == null -> {
                        NewUiStore.setStr(this@SettingsActivity,
                            "final_last_backup",
                            "Gagal impor sesi · $stamp")
                        toast(s.sessionImportFailed)
                    }
                    else -> {
                        val failed = outcome.expiredNames.size +
                            outcome.uncheckedNames.size +
                            outcome.notRestoredNames.size +
                            outcome.notOnDeviceNames.size
                        val importOk = RefreshLogic.importSucceeded(
                            outcome.totalInFile, outcome.restored, failed,
                            cancelled.get(),
                        )
                        NewUiStore.setStr(this@SettingsActivity,
                            "final_last_backup",
                            (if (importOk) "Impor sesi berhasil · "
                            else "Impor sesi sebagian · ") +
                                "${outcome.restored} sesi dipulihkan " +
                                "dari ${outcome.totalInFile} di file · $stamp")
                        if (importOk) {
                            RefreshCoordinator.requestRefresh(
                                this@SettingsActivity,
                                RefreshLogic.Trigger.IMPORT,
                                targetSlots = outcome.restoredSlots,
                                importSucceeded = true,
                            )
                        }
                        showSessionImportResult(outcome)
                    }
                }
            }
        }.start()
    }

    /** The export result sheet (mockup s3). */
    private fun showSessionExportResult(outcome: SessionExportOutcome) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        if (outcome.saved == 0 && outcome.failedNames.isEmpty()) {
            column.addView(TextView(this).apply {
                text = s.sessionNoSessions
                textSize = ts(14f)
                typeface = Fonts.regular(this@SettingsActivity)
                setTextColor(palette.textSecondary)
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.5f)
                setPadding(dp(4), dp(4), dp(4), 0)
                naturalText()
            })
        } else if (outcome.saved > 0) {
            column.addView(TextView(this).apply {
                text = s.sessionExportSummary(outcome.saved, outcome.total)
                textSize = ts(15f)
                typeface = Fonts.bold(this@SettingsActivity)
                setTextColor(palette.text)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(10))
                naturalText()
            })
            // "File" reads the same in both languages.
            column.addView(dialogRow("File", dialogValueView(outcome.fileName ?: "")))
            column.addView(dialogRow(s.sessionLocationTitle, dialogValueView(s.autoBackupDownloads)))
            column.addView(dialogRow(
                s.sessionExportedAtTitle,
                dialogValueView(formatStamp(outcome.exportedAt)),
            ))
        }
        if (outcome.skippedNames.isNotEmpty()) {
            column.addView(infoBox(s.sessionSkippedText(outcome.skippedNames)))
        }
        // Unread sessions are listed apart from the signed-out
        // ones: a read failure is not a sign-out (v1.5.36
        // rebuild 2).
        if (outcome.failedNames.isNotEmpty()) {
            column.addView(infoBox(s.sessionFailedText(outcome.failedNames)))
        }
        if (outcome.saved > 0) {
            column.addView(TextView(this).apply {
                text = s.sessionExportStaleNote
                textSize = ts(12.5f)
                typeface = Fonts.regular(this@SettingsActivity)
                setTextColor(palette.textSecondary)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), 0)
                naturalText()
            })
        }
        val uri = outcome.uri
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.sessionExportDoneTitle,
            content = column,
            primaryLabel = if (uri != null && uri.scheme == "content") s.sessionShareLabel else s.doneLabel,
            secondaryLabel = if (uri != null && uri.scheme == "content") s.doneLabel else null,
            onPrimary = {
                if (uri != null) shareSessionFile(uri)
            },
        )
    }

    /** The import result sheet (mockup s4). */
    private fun showSessionImportResult(outcome: SessionImportOutcome) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(TextView(this).apply {
            text = s.sessionImportSummary(outcome.restored, outcome.totalInFile)
            textSize = ts(15f)
            typeface = Fonts.bold(this@SettingsActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
            naturalText()
        })
        column.addView(TextView(this).apply {
            text = s.sessionImportKeptNote
            textSize = ts(13f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            setPadding(dp(4), 0, dp(4), dp(10))
            naturalText()
        })
        column.addView(infoBox(
            s.sessionVerifiedText(outcome.verified, outcome.restored),
        ))
        if (outcome.needManualNames.isNotEmpty()) {
            val text = s.sessionNeedManualTitle(outcome.needManualNames.size) + "\n" +
                outcome.needManualNames.joinToString(", ") + "\n" +
                s.sessionNeedManualNote(outcome.expiredNames.size, outcome.uncheckedNames.size)
            column.addView(infoBox(text))
        }
        if (outcome.notOnDeviceNames.isNotEmpty()) {
            column.addView(infoBox(s.sessionNotOnDeviceText(outcome.notOnDeviceNames)))
        }
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.sessionImportTitle,
            content = column,
            primaryLabel = s.doneLabel,
            onPrimary = {},
        )
    }

    /** A tinted box with wrapped text, for result-sheet notes. */
    private fun infoBox(text: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(palette.iconBoxBg, 14f, this@SettingsActivity)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(10), 0, 0) }
        }
        box.addView(TextView(this).apply {
            this.text = text
            textSize = ts(13f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.55f)
            naturalText()
        })
        return box
    }

    /** Shares the exported .enc file through the system sheet. */
    private fun shareSessionFile(uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, s.sessionShareLabel))
        } catch (_: Exception) {
            toast(s.sessionExportFailed)
        }
    }

    /**
     * The backup dialog (v1.5.6; auto backup section added
     * v1.5.16): the bar carries no text of its own anymore,
     * so the dialog shows the short explanation, then the
     * Auto Backup section (toggle, frequency, last backup,
     * backup file, Back up now, the sessions note), then the
     * same Export / Import buttons the row used to expand.
     * The launchers and file flows are unchanged; the manual
     * export and the automatic backup share one builder, so
     * their files are the same format.
     */
    private fun showBackup() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(dialogSwitchRow(
            s.autoBackupTitle, SettingsPrefs.isAutoBackup(this),
        ) { want ->
            SettingsPrefs.setAutoBackup(this, want)
            AutoBackupScheduler.reschedule(this)
        })
        val freqValue = dialogValueView(
            autoBackupFreqLabel(SettingsPrefs.autoBackupFreq(this)),
        )
        val freqTrailing = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(freqValue)
            val chevron = Ui.icon(
                this@SettingsActivity, R.drawable.ic_chev, palette.ringGray, 19,
            )
            chevron.layoutParams = LinearLayout.LayoutParams(dp(19), dp(19))
                .apply { setMargins(dp(6), 0, 0, 0) }
            addView(chevron)
        }
        val freqRow = dialogRow(s.autoBackupFreqTitle, freqTrailing)
        freqRow.onTap {
            showChoiceDialog(
                title = s.autoBackupFreqTitle,
                message = null,
                options = listOf(
                    SettingsPrefs.AB_FREQ_DAILY to s.autoBackupFreqDaily,
                    SettingsPrefs.AB_FREQ_WEEKLY to s.autoBackupFreqWeekly,
                ),
                selected = SettingsPrefs.autoBackupFreq(this),
            ) { value ->
                SettingsPrefs.setAutoBackupFreq(this, value)
                AutoBackupScheduler.reschedule(this)
                freqValue.text = autoBackupFreqLabel(value)
            }
        }
        column.addView(freqRow)
        val lastValue = dialogValueView(autoBackupLastLabel())
        column.addView(dialogRow(s.autoBackupLastTitle, lastValue))
        column.addView(dialogRow(
            s.autoBackupFileTitle,
            dialogValueView(s.autoBackupDownloads),
        ))
        val nowButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.accent, 14f, this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(47),
            ).apply { setMargins(0, dp(4), 0, 0) }
            onTap {
                Thread {
                    val ok = AutoBackup.runNow(this@SettingsActivity)
                    runOnUiThread {
                        lastValue.text = autoBackupLastLabel()
                        toast(
                            if (ok) s.toastBackupSaved
                            else s.toastAutoBackupFailed,
                        )
                    }
                }.start()
            }
        }
        nowButton.addView(TextView(this).apply {
            text = s.autoBackupNowLabel
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(Color.WHITE)
            naturalText()
        })
        column.addView(nowButton)
        column.addView(TextView(this).apply {
            text = s.autoBackupNote
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), 0)
            naturalText()
        })
        // -------------------------------------------- sessions (v1.5.35)
        column.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(16),
            )
        })
        column.addView(sessionSectionLabel())
        column.addView(TextView(this).apply {
            text = s.sessionSectionSub
            textSize = ts(13f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.45f)
            setPadding(0, dp(6), 0, dp(10))
            naturalText()
        })
        column.addView(dialogRow(
            s.sessionFileTitle,
            dialogValueView(s.autoBackupDownloads),
        ))
        val sessionLastSub = TextView(this).apply {
            text = sessionExportLastSubLabel()
            textSize = ts(12f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            isSingleLine = true
            setPadding(0, dp(2), 0, 0)
            naturalText()
        }
        sessionLastSubValue = sessionLastSub
        val sessionLastAge = dialogValueView(sessionExportLastAgeLabel())
        sessionLastValue = sessionLastAge
        val sessionLastRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(palette.iconBoxBg, 14f, this@SettingsActivity)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, dp(8)) }
        }
        val sessionLastCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        sessionLastCol.addView(TextView(this).apply {
            text = s.sessionLastTitle
            textSize = ts(15f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(palette.text)
            isSingleLine = true
            naturalText()
        })
        sessionLastCol.addView(sessionLastSub)
        sessionLastRow.addView(sessionLastCol)
        sessionLastRow.addView(sessionLastAge)
        column.addView(sessionLastRow)
        // -------------------------------------------- reminder (v1.5.36)
        column.addView(dialogSwitchRow(
            s.sessionReminderTitle, SettingsPrefs.isSessionReminder(this),
        ) { want ->
            SettingsPrefs.setSessionReminder(this, want)
            SessionReminderScheduler.reschedule(this)
            if (want) SessionReminder.checkNow(this)
        })
        val reminderIntervalValue = dialogValueView(
            s.sessionReminderIntervalLabel(
                SettingsPrefs.sessionReminderIntervalDays(this),
            ),
        )
        val reminderIntervalTrailing = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(reminderIntervalValue)
            val chevron = Ui.icon(
                this@SettingsActivity, R.drawable.ic_chev, palette.ringGray, 19,
            )
            chevron.layoutParams = LinearLayout.LayoutParams(dp(19), dp(19))
                .apply { setMargins(dp(6), 0, 0, 0) }
            addView(chevron)
        }
        val reminderIntervalRow = dialogRow(
            s.sessionReminderIntervalTitle, reminderIntervalTrailing,
        )
        reminderIntervalRow.onTap {
            showChoiceDialog(
                title = s.sessionReminderIntervalTitle,
                message = null,
                options = listOf("7", "14", "30").map { days ->
                    days to s.sessionReminderIntervalLabel(days.toInt())
                },
                selected = SettingsPrefs.sessionReminderIntervalDays(this)
                    .toString(),
            ) { value ->
                val days = value.toIntOrNull() ?: 14
                SettingsPrefs.setSessionReminderIntervalDays(this, days)
                SessionReminderScheduler.reschedule(this)
                reminderIntervalValue.text =
                    s.sessionReminderIntervalLabel(days)
                sessionReminderNoteValue?.text = s.sessionReminderNote(days)
            }
        }
        column.addView(reminderIntervalRow)
        val reminderNote = TextView(this).apply {
            text = s.sessionReminderNote(
                SettingsPrefs.sessionReminderIntervalDays(this@SettingsActivity),
            )
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(10))
            naturalText()
        }
        sessionReminderNoteValue = reminderNote
        column.addView(reminderNote)
        val exportSessionsButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.accent, 14f, this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(47),
            ).apply { setMargins(0, dp(4), 0, 0) }
            onTap { showSessionPasswordDialog(isExport = true, envelopeText = null) }
        }
        exportSessionsButton.addView(TextView(this).apply {
            text = s.exportSessionsLabel
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(Color.WHITE)
            naturalText()
        })
        column.addView(exportSessionsButton)
        column.addView(TextView(this).apply {
            text = s.sessionNote
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@SettingsActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), 0)
            naturalText()
        })
        val importSessionsButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.btnLightBg, 14f, this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(47),
            ).apply { setMargins(0, dp(10), 0, 0) }
            onTap { sessionImportLauncher.launch(arrayOf("*/*")) }
        }
        importSessionsButton.addView(TextView(this).apply {
            text = s.importSessionsLabel
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@SettingsActivity)
            setTextColor(palette.btnLightText)
            naturalText()
        })
        column.addView(importSessionsButton)
        column.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(14),
            )
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        buttons.addView(actionButton(
            R.drawable.ic_upload, s.exportLabel, palette.accent, Color.WHITE, Color.WHITE,
        ) { exportLauncher.launch("musespace-cadangan.json") })
        buttons.addView(actionButton(
            R.drawable.ic_download, s.importLabel, palette.btnLightBg, palette.btnLightText, palette.btnLightText,
        ) {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).setMargins(dp(10), 0, 0, 0)
        })
        column.addView(buttons)
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.backupTitle,
            message = s.backupDialogSub,
            messageCentered = false,
            content = column,
            primaryLabel = s.closeLabel,
            onPrimary = {},
        )
    }

    private fun confirmDeleteAll() {
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.deleteAllDialogTitle,
            message = s.deleteAllDialogMessage,
            primaryLabel = s.deleteAllConfirm,
            secondaryLabel = s.cancel,
            danger = true,
            onPrimary = {
                deleteAllData()
                toast(s.toastAllDeleted)
                finish()
            },
        )
    }

    private fun deleteAllData() {
        AccountStore.load(this).forEach { (slotId, _) ->
            AccountStore.remove(this, slotId)
            AccountMetaStore.remove(this, slotId)
        }
        AccountMetaStore.clearAll(this)
        UnreadStore.clearAll(this)
        UsageDiagStore.clearAll(this)
        UnreadScheduler.cancelAll(this)
        // v1.5.26: the label registry and the rolling auto
        // backup file are local data too, so a wipe takes them
        // as well - otherwise labels would come back and the
        // old account list could be re-imported from the file.
        // v1.5.30 (second rebuild): the auto backup lives in
        // the public Downloads folder now; the wipe deletes
        // that entry plus the legacy private file when it is
        // still there.
        LabelStore.clearAll(this)
        AutoBackup.delete(this)
        // v1.5.35: the encrypted session export in Downloads
        // is local data too, so a wipe takes it as well.
        SessionBackup.deleteExport(this)
    }

    // --------------------------------------------------------- export/import

    private fun writeExport(uri: Uri) {
        try {
            // Since v1.5.16 the JSON comes from the one shared
            // builder, so a manual export and an automatic
            // backup are the same format version 2 file.
            val text = BackupJson.build(this@SettingsActivity)
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            }
            toast(s.toastBackupSaved)
        } catch (_: Exception) {
            toast(s.toastExportFailed)
        }
    }

    /**
     * Hands a picked backup file to the merge import page
     * (v1.5.17). The file's text travels through a cache temp
     * file, not an intent extra: a backup with profile photos
     * can exceed what an intent can carry. The page itself
     * parses and imports (merge or replace, the user's pick
     * there); an unreadable file fails here with the usual
     * import-failed toast.
     */
    private fun openImportPage(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("empty")
            val temp = java.io.File(cacheDir, "import-backup.json")
            temp.writeText(text, Charsets.UTF_8)
            val intent = android.content.Intent(this, ImportActivity::class.java)
                .putExtra(ImportActivity.EXTRA_PATH, temp.absolutePath)
            importPageLauncher.launch(intent)
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
        } catch (_: Exception) {
            toast(s.toastImportFailed)
        }
    }

    // -------------------------------------------------------------- helpers

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)
    private fun ts(base: Float): Float = base * scale

    companion object {
        /** Opens straight into the Account Backup dialog
         *  (v1.5.36): the session reminder notification
         *  carries this extra, so tapping it lands where the
         *  refresh button sits. */
        const val EXTRA_OPEN_BACKUP = "open_backup"

        /**
         * The bar geometry of the v1.5.6 settings list: every
         * bar is BAR_HEIGHT tall with a 16dp radius, its icon
         * sits in a 24dp column ICON_GAP before the label, and
         * bars stack with BAR_GAP between them. One builder
         * (bar) makes every bar, so the heights and columns
         * cannot drift apart between bars.
         */
        private const val BAR_HEIGHT = 58
        private const val BAR_PAD_H = 16
        private const val ICON_COL = 24
        private const val ICON_GAP = 12
        private const val BAR_GAP = 10

        /** The delete bar's red, exactly as in the approved mockup. */
        private val DELETE_RED = Palette.rgb(0xE5, 0x48, 0x4D)
    }
}
