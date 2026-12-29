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

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.os.Bundle
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.content.res.ColorStateList
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Shared scaffold for the full settings pages (v1.5.17): the
 * back-button header the Settings screen uses, a scrolling
 * content column on the palette background, and the card
 * builders every page draws with, so all pages share the
 * app's card geometry (radius 16, hairline border, Manrope).
 */
object PageUi {

    class Scaffold(val root: LinearLayout, val content: LinearLayout)

    fun scaffold(
        activity: AppCompatActivity,
        palette: Palette,
        title: String,
        onBack: () -> Unit,
    ): Scaffold {
        fun dp(v: Int) = Ui.dp(activity, v)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), 0)
        }
        val back = FrameLayout(activity).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(palette.card)
                setStroke(dp(1), palette.border)
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            onTap { onBack() }
        }
        val backIcon = Ui.icon(activity, R.drawable.ic_back, palette.gearIcon, 18)
        backIcon.layoutParams = FrameLayout.LayoutParams(
            dp(18), dp(18), Gravity.CENTER,
        )
        back.addView(backIcon)
        header.addView(back)
        header.addView(TextView(activity).apply {
            text = title
            textSize = 19f
            typeface = Fonts.extraBold(activity)
            setTextColor(palette.text)
            setPadding(dp(12), 0, 0, 0)
            natural()
        })
        root.addView(header)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(32))
        }
        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            addView(content)
        }
        root.addView(scroll)
        Ui.applySystemBarInsets(root)
        return Scaffold(root, content)
    }

    /** One page card: palette surface, radius 16, hairline. */
    fun card(activity: AppCompatActivity, palette: Palette): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.cardDrawable(activity, 16f)
            setPadding(
                Ui.dp(activity, 16), Ui.dp(activity, 16),
                Ui.dp(activity, 16), Ui.dp(activity, 16),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, Ui.dp(activity, 10)) }
        }

    /** A titled text card, the FAQ / Privacy / Terms shape. */
    fun sectionCard(
        activity: AppCompatActivity,
        palette: Palette,
        scale: Float,
        title: String,
        body: String,
    ): View {
        val card = card(activity, palette)
        card.addView(TextView(activity).apply {
            text = title
            textSize = 15f * scale
            typeface = Fonts.bold(activity)
            setTextColor(palette.text)
            setLineSpacing(0f, 1.4f)
            natural()
        })
        card.addView(TextView(activity).apply {
            text = body
            textSize = 14f * scale
            typeface = Fonts.regular(activity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.55f)
            setPadding(0, Ui.dp(activity, 6), 0, 0)
            natural()
        })
        return card
    }

    /** Hairline divider inside a card. */
    fun divider(activity: AppCompatActivity, palette: Palette): View =
        View(activity).apply {
            setBackgroundColor(palette.border)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1,
            )
        }

    /** Left-aligned text with justification pinned off, the
     *  same discipline as the Settings screen. */
    fun TextView.natural() {
        textAlignment = View.TEXT_ALIGNMENT_TEXT_START
        justificationMode = Layout.JUSTIFICATION_MODE_NONE
    }

    /**
     * The weekly-reset line (v1.5.29): ONE builder shared by the
     * onboarding sample card and the dashboard account card, so
     * the rendered text is identical in both places by
     * construction — same size, font, colour, single line and
     * ellipsize. Callers only attach their own layout params.
     * [resetRaw] may be null on the dashboard while a check is
     * still running; that renders as an empty line.
     */
    fun resetLineView(
        activity: AppCompatActivity,
        palette: Palette,
        scale: Float,
        s: Strings,
        resetRaw: String?,
    ): TextView = TextView(activity).apply {
        text = resetRaw?.let { s.weeklyResetLine(it) } ?: ""
        // v1.5.27: the Indonesian reset line runs at 10sp
        // (option A, unchanged) while English runs at 11.5sp
        // times a LOCAL 1.15 factor, 13.2sp (option B). The
        // factor is local to this label, not the global text
        // scale, which is locked to Small (1.0x) since v1.5.27.
        textSize = (if (s.english) 11.5f * 1.15f else 10f) * scale
        typeface = Fonts.regular(activity)
        setTextColor(palette.textFaint)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        natural()
    }

    /**
     * The sample account card (v1.5.18): the final account
     * card design drawn with fixed sample data, shared by the
     * Theme page preview and the onboarding guide's second
     * slide. The dashboard draws the same geometry with real
     * account data (see MainActivity's account card).
     * [resetRaw] is the sample reset date in the language's
     * stored shape; [tokenAmount] the sample token figure.
     */
    fun sampleAccountCard(
        activity: AppCompatActivity,
        palette: Palette,
        scale: Float,
        s: Strings,
        resetRaw: String,
        tokenAmount: String,
    ): View {
        fun dp(v: Int) = Ui.dp(activity, v)
        fun ts(base: Float) = base * scale
        val card = card(activity, palette)
        card.setPadding(dp(16), dp(14), dp(16), dp(14))
        // Header: avatar with the green dot, name + plan
        // badge, and the three card icons.
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatarBox = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        }
        avatarBox.addView(TextView(activity).apply {
            text = "S"
            textSize = ts(19f)
            typeface = Fonts.semiBold(activity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.circle(palette.accent)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        })
        val dotRing = FrameLayout(activity).apply {
            background = Ui.circle(palette.card)
            layoutParams = FrameLayout.LayoutParams(
                dp(12), dp(12), Gravity.BOTTOM or Gravity.END,
            )
        }
        dotRing.addView(View(activity).apply {
            background = Ui.circle(Palette.GREEN)
            layoutParams = FrameLayout.LayoutParams(
                dp(8), dp(8), Gravity.CENTER,
            )
        })
        avatarBox.addView(dotRing)
        head.addView(avatarBox)
        val nameCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        nameCol.addView(TextView(activity).apply {
            text = "Xsrazy"
            textSize = ts(16.5f)
            typeface = Fonts.bold(activity)
            setTextColor(palette.text)
            isSingleLine = true
            natural()
        })
        nameCol.addView(TextView(activity).apply {
            text = s.planFree
            textSize = ts(9.5f)
            typeface = Fonts.bold(activity)
            setTextColor(palette.iconBlue)
            background = Ui.rounded(palette.iconBoxBg, 99f, activity)
            setPadding(dp(7), dp(2), dp(7), dp(2))
            isSingleLine = true
            // v1.5.22: no negative left margin any more. The pill
            // background starts flush with the name's left edge
            // (the v1.5.19 -7dp shift is revoked); the text
            // inside still starts 7dp in, from the padding above.
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(4), 0, 0) }
            natural()
        })
        head.addView(nameCol)
        fun headIcon(res: Int, color: Int, startMargin: Int): ImageView =
            Ui.icon(activity, res, color, 20).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                    .apply { setMargins(dp(startMargin), 0, 0, 0) }
            }
        head.addView(headIcon(R.drawable.ic_open, palette.textFaint, 2))
        head.addView(headIcon(R.drawable.ic_pin, palette.accent, 14))
        head.addView(headIcon(R.drawable.ic_more_vert, palette.textFaint, 14))
        card.addView(head)
        // Weekly bar row: full-width bar, bold accent percent.
        val weekly = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, 0)
        }
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(palette.track, 99f, activity)
            layoutParams = LinearLayout.LayoutParams(0, dp(8), 1f)
        }
        bar.addView(View(activity).apply {
            background = Ui.rounded(palette.accent, 99f, activity)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 34f,
            )
        })
        bar.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 66f,
            )
        })
        weekly.addView(bar)
        weekly.addView(TextView(activity).apply {
            text = "34%"
            textSize = ts(15f)
            typeface = Fonts.extraBold(activity)
            setTextColor(palette.iconBlue)
            setPadding(dp(10), 0, 0, 0)
        })
        card.addView(weekly)
        // Bottom row: reset text left, token pill right.
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, 0)
        }
        // v1.5.29: the reset line comes from the shared builder,
        // so it renders exactly like the dashboard card's.
        bottom.addView(resetLineView(activity, palette, scale, s, resetRaw).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        })
        bottom.addView(TextView(activity).apply {
            text = s.extraTokensPill(0, tokenAmount)
            textSize = ts(12f)
            typeface = Fonts.semiBold(activity)
            setTextColor(palette.iconBlue)
            background = Ui.rounded(palette.iconBoxBg, 99f, activity)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            isSingleLine = true
            natural()
        })
        card.addView(bottom)
        return card
    }
}

/** The rainbow wheel dot of the Theme page's custom colour
 *  row (v1.5.18): a small circle painted with a sweep of the
 *  colour wheel. */
class RainbowDotView(context: android.content.Context) : View(context) {
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = SweepGradient(
            size / 2f, size / 2f,
            intArrayOf(
                Color.rgb(0xE5, 0x48, 0x4D), Color.rgb(0xEC, 0x48, 0x99),
                Color.rgb(0x8B, 0x5C, 0xF6), Color.rgb(0x00, 0x82, 0xFB),
                Color.rgb(0x06, 0xB6, 0xD4), Color.rgb(0x1F, 0x9D, 0x57),
                Color.rgb(0xD9, 0xA4, 0x04), Color.rgb(0xE8, 0x91, 0x2D),
                Color.rgb(0xE5, 0x48, 0x4D),
            ),
            null,
        )
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    }
}

/**
 * The full settings pages (v1.5.17). Until this version the
 * info bars of the Settings screen opened dialogs; now About,
 * FAQ, Changelog, Help, Privacy Policy, Terms of Service and
 * Open Source are proper pages in the app's card style, and
 * the Theme bar opens the Theme page (mode choices, the new
 * accent colour card, and its live preview). One activity
 * serves every kind; the Settings screen passes [EXTRA_KIND].
 */
class InfoPageActivity : AppCompatActivity() {

    private lateinit var palette: Palette
    private var scale = 1f
    private val s: Strings get() = Strings.of(this)
    private var builtAccent: String = ""
    private var builtNight: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        palette = Palette.of(this)
        // Dark status bar icons in light mode (v1.5.26), same
        // rule as the dashboard: the info page background is
        // light, so the time and system icons stay readable.
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night
        scale = SettingsPrefs.textScale(this)
        builtAccent = SettingsPrefs.accent(this)
        builtNight = palette.night
        val kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_ABOUT
        val scaffold = PageUi.scaffold(
            this, palette, titleFor(kind),
        ) { finish() }
        setContentView(scaffold.root)
        when (kind) {
            KIND_ABOUT -> buildAbout(scaffold.content)
            KIND_FAQ -> s.faqItems.forEach { (q, a) ->
                scaffold.content.addView(
                    PageUi.sectionCard(this, palette, scale, q, a),
                )
            }
            KIND_CHANGELOG -> buildChangelog(scaffold.content)
            KIND_HELP -> buildHelp(scaffold.content)
            KIND_PRIVACY -> buildLegal(scaffold, s.privacySections)
            KIND_TERMS -> buildLegal(scaffold, s.termsSections)
            KIND_OPENSOURCE -> buildOpenSource(scaffold)
            KIND_THEME -> buildTheme(scaffold.content)
        }
    }

    override fun onResume() {
        super.onResume()
        // A theme or accent change made elsewhere (or the
        // night-mode flip AppCompatDelegate performs) rebuilds
        // the page so its colours are never stale.
        val now = Palette.of(this)
        if (SettingsPrefs.accent(this) != builtAccent ||
            now.night != builtNight
        ) {
            recreate()
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    private fun titleFor(kind: String): String = when (kind) {
        KIND_FAQ -> s.faqTitle
        KIND_CHANGELOG -> s.changelogTitle
        KIND_HELP -> s.helpTitle
        KIND_PRIVACY -> s.privacyTitle
        KIND_TERMS -> s.termsTitle
        KIND_OPENSOURCE -> s.openSourceTitle
        KIND_THEME -> s.themeTitle
        else -> s.aboutTitle
    }

    // ------------------------------------------------------------- About

    /**
     * About (v1.5.17): app facts only, per the owner's order.
     * The shipped logo artwork (scaled, never redrawn), the
     * app name, the version pill, the short description, the
     * Developer card, and the tagline. Since v1.5.19 the
     * card holds only the Developer row, matching the
     * owner's newest info file (the Updated and License rows
     * are gone). The quota-check diagnostics that used to
     * ride along in the About dialog are gone from here
     * entirely.
     */
    private fun buildAbout(content: LinearLayout) {
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        center.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
        })
        center.addView(TextView(this).apply {
            text = "MuseSpace"
            textSize = ts(25f)
            typeface = Fonts.extraBold(this@InfoPageActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        center.addView(TextView(this).apply {
            text = s.versionPill(BuildConfig.VERSION_NAME)
            textSize = ts(13f)
            typeface = Fonts.bold(this@InfoPageActivity)
            setTextColor(palette.iconBlue)
            gravity = Gravity.CENTER
            background = Ui.rounded(palette.iconBoxBg, 99f, this@InfoPageActivity)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(10), 0, 0) }
        })
        center.addView(TextView(this).apply {
            text = s.aboutDesc
            textSize = ts(14.5f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.55f)
            setPadding(dp(10), dp(18), dp(10), 0)
        })
        content.addView(center)

        val card = PageUi.card(this, palette).apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
                setMargins(0, dp(26), 0, 0)
            }
        }
        val rows = listOf(
            s.aboutMadeByLabel to s.aboutMadeByValue,
        )
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) card.addView(PageUi.divider(this, palette))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(14), 0, dp(14))
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = ts(14.5f)
                typeface = Fonts.semiBold(this@InfoPageActivity)
                setTextColor(palette.textSecondary)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
                with(PageUi) { natural() }
            })
            row.addView(TextView(this).apply {
                text = value
                textSize = ts(14.5f)
                typeface = Fonts.bold(this@InfoPageActivity)
                setTextColor(palette.text)
                with(PageUi) { natural() }
            })
            card.addView(row)
        }
        content.addView(card)
        content.addView(TextView(this).apply {
            text = s.aboutTagline
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textFaint)
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        })
    }

    // --------------------------------------------------------- Changelog

    /**
     * Changelog (v1.5.17): one card per version, parsed out of
     * the same [Strings.changelogBody] text the dialog page
     * used to print, so there is exactly one source for the
     * history. The newest card carries the LATEST pill and
     * accent dots; older cards use grey dots.
     */
    private fun buildChangelog(content: LinearLayout) {
        val entries = s.changelogBody.split("\n\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        entries.forEachIndexed { index, block ->
            val lines = block.lines()
            val header = lines.firstOrNull().orEmpty()
            val version = header.substringBefore(" (").trim()
            val date = header.substringAfter("(", "")
                .substringBefore(")").trim()
            val newest = index == 0
            val card = PageUi.card(this, palette)
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(this).apply {
                text = version
                textSize = ts(16f)
                typeface = Fonts.extraBold(this@InfoPageActivity)
                setTextColor(palette.text)
            })
            if (newest) {
                head.addView(TextView(this).apply {
                    text = s.changelogLatestTag
                    textSize = ts(11f)
                    typeface = Fonts.extraBold(this@InfoPageActivity)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    background = Ui.rounded(
                        palette.accent, 99f, this@InfoPageActivity,
                    )
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { setMargins(dp(9), 0, 0, 0) }
                })
            }
            head.addView(TextView(this).apply {
                text = date
                textSize = ts(13f)
                typeface = Fonts.semiBold(this@InfoPageActivity)
                setTextColor(palette.textFaint)
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            })
            card.addView(head)
            lines.drop(1)
                .map { it.trim().removePrefix("- ").trim() }
                .filter { it.isNotEmpty() }
                .forEach { entry ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(9), 0, 0)
                    }
                    row.addView(View(this).apply {
                        background = Ui.circle(
                            if (newest) palette.accent else palette.ringGray,
                        )
                        layoutParams = LinearLayout.LayoutParams(dp(7), dp(7))
                            .apply { setMargins(0, dp(6), 0, 0) }
                    })
                    row.addView(TextView(this).apply {
                        text = entry
                        textSize = ts(14f)
                        typeface = Fonts.regular(this@InfoPageActivity)
                        setTextColor(palette.chipText)
                        setLineSpacing(0f, 1.55f)
                        setPadding(dp(10), 0, 0, 0)
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                        )
                        with(PageUi) { natural() }
                    })
                    card.addView(row)
                }
            content.addView(card)
        }
    }

    // -------------------------------------------------------------- Help

    /**
     * Help (v1.5.17): one card per topic, with a soft accent
     * icon chip. Owner's revision: the chip aligns with the
     * TITLE line, so the row is top-aligned, never centred
     * against the whole text block.
     */
    private fun buildHelp(content: LinearLayout) {
        s.helpItems.forEach { (iconKey, title, body) ->
            val card = PageUi.card(this, palette).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
            val chip = FrameLayout(this).apply {
                background = Ui.rounded(palette.iconBoxBg, 12f, this@InfoPageActivity)
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            }
            val iconRes = when (iconKey) {
                "switch" -> R.drawable.ic_refresh
                "manage" -> R.drawable.ic_pencil
                "moon" -> R.drawable.ic_moon
                "phone" -> R.drawable.ic_upload
                else -> R.drawable.ic_plus
            }
            val icon = Ui.icon(this, iconRes, palette.iconBlue, 20)
            icon.layoutParams = FrameLayout.LayoutParams(
                dp(20), dp(20), Gravity.CENTER,
            )
            chip.addView(icon)
            card.addView(chip)
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            }
            texts.addView(TextView(this).apply {
                text = title
                textSize = ts(15f)
                typeface = Fonts.bold(this@InfoPageActivity)
                setTextColor(palette.text)
                setLineSpacing(0f, 1.4f)
                // The title is vertically centred against the
                // icon chip beside it (v1.5.18): the title box
                // is exactly the chip's height, text centred.
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(38),
                )
                with(PageUi) { natural() }
            })
            texts.addView(TextView(this).apply {
                text = body
                textSize = ts(14f)
                typeface = Fonts.regular(this@InfoPageActivity)
                setTextColor(palette.textSecondary)
                setLineSpacing(0f, 1.55f)
                setPadding(0, dp(4), 0, 0)
                with(PageUi) { natural() }
            })
            card.addView(texts)
            content.addView(card)
        }
    }

    /**
     * The legal pages (v1.5.18): Privacy Policy and Terms of
     * Service share one shape, the section cards plus the
     * small "last updated" footer at the very bottom of the
     * page, the same footer pattern as Open Source.
     */
    private fun buildLegal(
        scaffold: PageUi.Scaffold,
        sections: List<Pair<String, String>>,
    ) {
        sections.forEach { (t, b) ->
            scaffold.content.addView(
                PageUi.sectionCard(this, palette, scale, t, b),
            )
        }
        scaffold.root.addView(TextView(this).apply {
            text = s.legalUpdatedFooter
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textFaint)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(18))
        })
    }

    // -------------------------------------------------------- Open Source

    /**
     * Open Source (v1.5.17, the owner's option C): the intro,
     * one card with the three licence rows (name and licence
     * only), no note under the card, and the copyright line as
     * a small footer at the very bottom of the page.
     */
    private fun buildOpenSource(scaffold: PageUi.Scaffold) {
        scaffold.content.addView(TextView(this).apply {
            text = s.openSourceIntro
            textSize = ts(14.5f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.6f)
            setPadding(dp(4), dp(2), dp(4), dp(16))
            with(PageUi) { natural() }
        })
        val card = PageUi.card(this, palette).apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        s.openSourceRows.forEachIndexed { index, (name, license) ->
            if (index > 0) card.addView(PageUi.divider(this, palette))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(14), 0, dp(14))
            }
            row.addView(TextView(this).apply {
                text = name
                textSize = ts(15f)
                typeface = Fonts.bold(this@InfoPageActivity)
                setTextColor(palette.text)
                with(PageUi) { natural() }
            })
            row.addView(TextView(this).apply {
                text = license
                textSize = ts(13.5f)
                typeface = Fonts.regular(this@InfoPageActivity)
                setTextColor(palette.textSecondary)
                setPadding(0, dp(3), 0, 0)
                with(PageUi) { natural() }
            })
            card.addView(row)
        }
        scaffold.content.addView(card)
        scaffold.root.addView(TextView(this).apply {
            text = s.openSourceFooter
            textSize = ts(12.5f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textFaint)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(18))
        })
    }

    // ------------------------------------------------------------- Theme

    /**
     * The Theme page (v1.5.17; enriched in v1.5.18): the mode
     * choices (the same three the old dialog offered), then
     * the accent colour card with ten named circles in two
     * rows, the custom colour row with its picker, and a live
     * preview (the final account card design) drawn in the
     * picked accent.
     */
    private fun buildTheme(content: LinearLayout) {
        // Mode choices.
        val modeCard = PageUi.card(this, palette).apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        val modes = listOf(
            SettingsPrefs.THEME_LIGHT to s.themeLight,
            SettingsPrefs.THEME_DARK to s.themeDark,
            SettingsPrefs.THEME_SYSTEM to s.themeSystem,
        )
        val currentMode = SettingsPrefs.theme(this)
        modes.forEachIndexed { index, (value, label) ->
            if (index > 0) modeCard.addView(PageUi.divider(this, palette))
            val selected = value == currentMode
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(14), 0, dp(14))
                onTap {
                    SettingsPrefs.setTheme(this@InfoPageActivity, value)
                    recreate()
                }
            }
            row.addView(TextView(this).apply {
                text = label
                textSize = ts(15f)
                typeface = Fonts.semiBold(this@InfoPageActivity)
                setTextColor(if (selected) palette.iconBlue else palette.text)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
                with(PageUi) { natural() }
            })
            if (selected) {
                // v1.5.22: the filled-circle check, like every
                // other selection mark (the old 9dp dot is gone).
                row.addView(Ui.checkCircle(this, palette, 20))
            }
            modeCard.addView(row)
        }
        content.addView(modeCard)

        // Accent colour card.
        val accentCard = PageUi.card(this, palette).apply {
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
                setMargins(0, dp(8), 0, dp(10))
            }
        }
        accentCard.addView(TextView(this).apply {
            text = s.accentTitle
            textSize = ts(15.5f)
            typeface = Fonts.bold(this@InfoPageActivity)
            setTextColor(palette.text)
            with(PageUi) { natural() }
        })
        // Ten colours in two rows of five (v1.5.18), each
        // circle with its name under it.
        val currentAccent = SettingsPrefs.accent(this)
        Accents.ALL.chunked(5).forEachIndexed { rowIndex, rowDefs ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(if (rowIndex == 0) 15 else 12), 0, 0)
            }
            rowDefs.forEach { def ->
                val selected = def.key == currentAccent
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                    )
                    onTap {
                        SettingsPrefs.setAccent(
                            this@InfoPageActivity, def.key,
                        )
                        recreate()
                    }
                }
                val wrap = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                }
                if (selected) {
                    wrap.addView(View(this).apply {
                        background = Ui.ring(
                            def.color, 3, this@InfoPageActivity,
                        )
                        layoutParams = FrameLayout.LayoutParams(
                            dp(44), dp(44), Gravity.CENTER,
                        )
                    })
                }
                wrap.addView(View(this).apply {
                    background = Ui.circle(def.color)
                    layoutParams = FrameLayout.LayoutParams(
                        dp(40), dp(40), Gravity.CENTER,
                    )
                })
                cell.addView(wrap)
                cell.addView(TextView(this).apply {
                    text = s.accentName(def.key)
                    textSize = ts(10.5f)
                    typeface = Fonts.semiBold(this@InfoPageActivity)
                    setTextColor(
                        if (selected) palette.text else palette.textSecondary,
                    )
                    // Centred under its circle (v1.5.19, the
                    // owner's correction): the label spans the
                    // whole cell and its text is centred, so
                    // the name sits exactly under the middle
                    // of the circle above it.
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    isSingleLine = true
                    setPadding(0, dp(5), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                })
                row.addView(cell)
            }
            accentCard.addView(row)
        }
        accentCard.addView(TextView(this).apply {
            text = s.accentSelected(s.accentName(currentAccent))
            textSize = ts(13f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.5f)
            setPadding(0, dp(13), 0, 0)
            with(PageUi) { natural() }
        })
        // The custom colour row (v1.5.18): a rainbow dot, the
        // row's two lines, and a chevron; opens the picker.
        val customDivider = PageUi.divider(this, palette).apply {
            layoutParams = (layoutParams as LinearLayout.LayoutParams)
                .apply { setMargins(0, dp(15), 0, 0) }
        }
        accentCard.addView(customDivider)
        val customRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, dp(2))
            onTap { showColorPicker() }
        }
        customRow.addView(RainbowDotView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        })
        val customTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        customTexts.addView(TextView(this).apply {
            text = s.customColorTitle
            textSize = ts(14.5f)
            typeface = Fonts.semiBold(this@InfoPageActivity)
            setTextColor(
                if (currentAccent == SettingsPrefs.ACCENT_CUSTOM) {
                    palette.iconBlue
                } else {
                    palette.text
                },
            )
            with(PageUi) { natural() }
        })
        customTexts.addView(TextView(this).apply {
            text = s.customColorSub
            textSize = ts(12f)
            typeface = Fonts.regular(this@InfoPageActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(2), 0, 0)
            with(PageUi) { natural() }
        })
        customRow.addView(customTexts)
        customRow.addView(Ui.icon(
            this, R.drawable.ic_chev, palette.textFaint, 18,
        ))
        accentCard.addView(customRow)
        content.addView(accentCard)

        // Live preview in the picked accent.
        content.addView(TextView(this).apply {
            text = s.previewLabel
            textSize = ts(12f)
            typeface = Fonts.extraBold(this@InfoPageActivity)
            setTextColor(palette.textFaint)
            letterSpacing = 0.08f
            setPadding(dp(4), dp(10), 0, dp(9))
            with(PageUi) { natural() }
        })
        content.addView(
            PageUi.sampleAccountCard(
                this, palette, scale, s, s.previewResetRaw, "31B",
            ),
        )
    }

    /**
     * The custom colour picker (v1.5.18; an RGB picker
     * since v1.5.19, the owner's order): three sliders for
     * the red, green, and blue channels, each with its
     * numeric value, a live preview strip, and the hex
     * label. Apply saves the colour as the custom accent
     * and rebuilds the page in it, exactly as before.
     */
    private fun showColorPicker() {
        var picked = SettingsPrefs.customAccentColor(this)
        val channels = intArrayOf(
            Color.red(picked), Color.green(picked), Color.blue(picked),
        )
        val contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val strip = View(this).apply {
            background = Ui.rounded(picked, 12f, this@InfoPageActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44),
            )
        }
        val hexLabel = TextView(this).apply {
            text = hexText(picked)
            textSize = ts(13f)
            typeface = Fonts.semiBold(this@InfoPageActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
            with(PageUi) { natural() }
        }
        contentBox.addView(strip)
        contentBox.addView(hexLabel)
        val letters = listOf("R", "G", "B")
        val channelColors = listOf(
            Palette.rgb(0xE5, 0x48, 0x4D), Palette.rgb(0x16, 0xA3, 0x4A),
            Palette.rgb(0x00, 0x82, 0xFB),
        )
        letters.forEachIndexed { index, letter ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(TextView(this).apply {
                text = letter
                textSize = ts(14f)
                typeface = Fonts.extraBold(this@InfoPageActivity)
                setTextColor(channelColors[index])
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    dp(22), ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                with(PageUi) { natural() }
            })
            val valueLabel = TextView(this).apply {
                text = channels[index].toString()
                textSize = ts(13.5f)
                typeface = Fonts.semiBold(this@InfoPageActivity)
                setTextColor(palette.text)
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    dp(34), ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                with(PageUi) { natural() }
            }
            val slider = SeekBar(this).apply {
                max = 255
                progress = channels[index]
                progressTintList =
                    ColorStateList.valueOf(channelColors[index])
                thumbTintList =
                    ColorStateList.valueOf(channelColors[index])
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { setMargins(dp(8), 0, dp(4), 0) }
                setOnSeekBarChangeListener(object :
                    SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        bar: SeekBar?, value: Int, fromUser: Boolean,
                    ) {
                        channels[index] = value
                        valueLabel.text = value.toString()
                        picked = Color.rgb(
                            channels[0], channels[1], channels[2],
                        )
                        strip.background = Ui.rounded(
                            picked, 12f, this@InfoPageActivity,
                        )
                        hexLabel.text = hexText(picked)
                    }

                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            row.addView(slider)
            row.addView(valueLabel)
            contentBox.addView(row)
        }
        ThemedDialogs.show(
            activity = this,
            palette = palette,
            scale = scale,
            title = s.pickColorTitle,
            content = contentBox,
            primaryLabel = s.applyLabel,
            secondaryLabel = s.closeLabel,
            onPrimary = {
                SettingsPrefs.setCustomAccentColor(this, picked)
                SettingsPrefs.setAccent(this, SettingsPrefs.ACCENT_CUSTOM)
                recreate()
            },
            onSecondary = {},
        )
    }

    private fun hexText(color: Int): String =
        String.format("#%06X", color and 0xFFFFFF)

    // -------------------------------------------------------------- helpers

    private fun dp(value: Int): Int = Ui.dp(this, value)
    private fun ts(base: Float): Float = base * scale

    companion object {
        const val EXTRA_KIND = "kind"
        const val KIND_ABOUT = "about"
        const val KIND_FAQ = "faq"
        const val KIND_CHANGELOG = "changelog"
        const val KIND_HELP = "help"
        const val KIND_PRIVACY = "privacy"
        const val KIND_TERMS = "terms"
        const val KIND_OPENSOURCE = "opensource"
        const val KIND_THEME = "theme"
    }
}
