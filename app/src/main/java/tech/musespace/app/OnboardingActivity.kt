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

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

/**
 * The first-open guide (v1.5.17; copy from the owner's
 * EN & ID onboarding file in v1.5.19, word for word):
 * three slides shown ONCE, the very first time the app
 * opens, before anything else. On every slide the content
 * starts at 16.4 percent of the screen height. Slide 1 is
 * the shipped logo, the headline, and the intro; slides 2
 * and 3 put the headline and its line ABOVE the card.
 * Slide 2's card is the final account card design; slide 3
 * shows the detailed backup card and the import row, with
 * a little extra room between its line and the card (the
 * owner's precision note, so its breathing space balances
 * slide 2). Dot indicator, Next / Skip on slide 1, and
 * Next / Back on slides 2 and 3 (slide 3 gained its real
 * Back button in v1.5.19). Seeing it (by finishing or
 * skipping) sets the preference flag so it never shows
 * again.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var palette: Palette
    private var scale = 1f
    private val s: Strings get() = Strings.of(this)
    private var slide = 0
    private lateinit var contentBox: LinearLayout
    private lateinit var dotsBox: LinearLayout
    private lateinit var primaryButton: TextView
    private lateinit var secondaryButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v1.5.29: first-install language backstop (owner's
        // order) — MainActivity already runs this before
        // launching the guide, but the guide reads Strings
        // lazily, so make sure the default is stored here too.
        SettingsPrefs.ensureFirstInstallLanguage(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        palette = Palette.of(this)
        scale = SettingsPrefs.textScale(this)
        // Dark status bar icons in light mode so the time and
        // system icons stay readable on the light background
        // (same pattern as the lock screen fix in v1.5.24,
        // without the lock condition: the guide has no lock).
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            setPadding(dp(24), 0, dp(24), 0)
        }
        // The content scrolls on a short screen (v1.5.26): the
        // headline boxes grow with the text now, so on a narrow
        // screen with Large text the content can be taller than
        // the display. The ScrollView is only a safety net - on
        // a normal screen everything fits and nothing scrolls,
        // in exactly the same positions as v1.5.25.
        val scroller = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            isFillViewport = true
        }
        contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        scroller.addView(contentBox)
        root.addView(scroller)
        dotsBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        }
        root.addView(dotsBox)
        primaryButton = TextView(this).apply {
            textSize = 15.5f * scale
            typeface = Fonts.extraBold(this@OnboardingActivity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.rounded(palette.accent, 16f, this@OnboardingActivity)
            setPadding(0, dp(15), 0, dp(15))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            onTap { if (slide >= 2) finishGuide() else show(slide + 1) }
        }
        root.addView(primaryButton)
        secondaryButton = TextView(this).apply {
            textSize = 14.5f * scale
            typeface = Fonts.semiBold(this@OnboardingActivity)
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondary)
            setPadding(0, dp(13), 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            onTap {
                when (slide) {
                    0 -> finishGuide()
                    1 -> show(0)
                    else -> show(1)
                }
            }
        }
        root.addView(secondaryButton)
        Ui.applySystemBarInsets(root)
        setContentView(root)
        show(0)
    }

    private fun show(index: Int) {
        slide = index
        contentBox.removeAllViews()
        dotsBox.removeAllViews()
        val last = index == 2
        primaryButton.text = if (last) s.obStart else s.obNext
        // Slide 1: Skip. Slides 2 and 3: Back (slide 3's is
        // a real button since v1.5.19, the owner's order).
        secondaryButton.text = if (index == 0) s.obSkip else s.obBack
        for (i in 0..2) {
            val active = i == index
            dotsBox.addView(View(this).apply {
                background = Ui.rounded(
                    if (active) palette.accent else palette.ringGray,
                    99f, this@OnboardingActivity,
                )
                layoutParams = LinearLayout.LayoutParams(
                    if (active) dp(22) else dp(7), dp(7),
                ).apply { setMargins(dp(3), 0, dp(3), 0) }
            })
        }
        // The content starts at 16.4 percent of the screen
        // height on every slide: a spacer fills the room above
        // it (the root already carries the status bar inset as
        // its top padding, so the spacer only covers the rest).
        val target = (resources.displayMetrics.heightPixels * 0.164f).toInt()
        val statusId = resources.getIdentifier(
            "status_bar_height", "dimen", "android",
        )
        val statusPx = if (statusId > 0) {
            resources.getDimensionPixelSize(statusId)
        } else {
            dp(24)
        }
        contentBox.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (target - statusPx).coerceAtLeast(0),
            )
        })
        when (index) {
            0 -> buildIntro()
            1 -> buildQuota()
            else -> buildBackup()
        }
    }

    /** Slide 1: the shipped logo, headline, and intro text. */
    private fun buildIntro() {
        contentBox.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo_mark)
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
        })
        contentBox.addView(headline(s.ob1Title, dp(30)))
        contentBox.addView(bodyText(s.ob1Body, dp(14)))
    }

    /** Slide 2: headline and line above the final account
     *  card design, drawn with sample data. */
    private fun buildQuota() {
        contentBox.addView(headlineBlock(s.ob2Title, s.ob2Body))
        contentBox.addView(
            PageUi.sampleAccountCard(
                this, palette, scale, s, s.obResetRaw, "1M",
            ).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(40), 0, 0) }
            },
        )
    }

    /** Slide 3: headline and line above the detailed backup
     *  card and the small import card under it. The card sits
     *  at the same 40dp as slide 2's (v1.5.27): slide 3 was
     *  34dp, 6dp higher, and the owner asked to align them. */
    private fun buildBackup() {
        contentBox.addView(headlineBlock(s.ob3Title, s.ob3Body))
        val card = PageUi.card(this, palette).apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(40), 0, 0) }
        }
        // File row: download chip, file name and its line, check.
        val fileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chip = FrameLayout(this).apply {
            background = Ui.rounded(palette.iconBoxBg, 12f, this@OnboardingActivity)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        val icon = Ui.icon(this, R.drawable.ic_download, palette.iconBlue, 21)
        icon.layoutParams = FrameLayout.LayoutParams(
            dp(21), dp(21), Gravity.CENTER,
        )
        chip.addView(icon)
        fileRow.addView(chip)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        texts.addView(TextView(this).apply {
            text = s.obBackupFileName
            textSize = 14.5f * scale
            typeface = Fonts.bold(this@OnboardingActivity)
            setTextColor(palette.text)
            with(PageUi) { natural() }
        })
        texts.addView(TextView(this).apply {
            text = s.obBackupFileSub
            textSize = 12.5f * scale
            typeface = Fonts.regular(this@OnboardingActivity)
            setTextColor(palette.textSecondary)
            setPadding(0, dp(2), 0, 0)
            with(PageUi) { natural() }
        })
        fileRow.addView(texts)
        fileRow.addView(Ui.checkCircle(this, palette, 20))
        card.addView(fileRow)
        card.addView(dividerWithTop(13))
        // Auto backup row with its switch on.
        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, 0)
        }
        autoRow.addView(TextView(this).apply {
            text = s.obAutoBackupRow
            textSize = 14f * scale
            typeface = Fonts.semiBold(this@OnboardingActivity)
            setTextColor(palette.text)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            with(PageUi) { natural() }
        })
        val switchTrack = FrameLayout(this).apply {
            background = Ui.rounded(palette.accent, 99f, this@OnboardingActivity)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(27))
        }
        switchTrack.addView(View(this).apply {
            background = Ui.circle(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(
                dp(21), dp(21), Gravity.CENTER_VERTICAL or Gravity.END,
            ).apply { setMargins(0, 0, dp(3), 0) }
        })
        autoRow.addView(switchTrack)
        card.addView(autoRow)
        card.addView(dividerWithTop(13))
        // Saved accounts row: overlapping avatars and the count.
        val stackRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, 0)
        }
        val stack = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(62), dp(26))
        }
        val stackColors = listOf(
            Accents.ALL[0].color, Accents.ALL[1].color, Accents.ALL[2].color,
        )
        val stackLetters = listOf("A", "B", "C")
        stackColors.forEachIndexed { i, color ->
            stack.addView(TextView(this).apply {
                text = stackLetters[i]
                textSize = 11f * scale
                typeface = Fonts.bold(this@OnboardingActivity)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(2), palette.card)
                }
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26))
                    .apply { setMargins(dp(i * 18), 0, 0, 0) }
            })
        }
        stackRow.addView(stack)
        stackRow.addView(TextView(this).apply {
            text = s.obAccountsSaved(28)
            textSize = 13f * scale
            typeface = Fonts.regular(this@OnboardingActivity)
            setTextColor(palette.textSecondary)
            setPadding(dp(10), 0, 0, 0)
            with(PageUi) { natural() }
        })
        card.addView(stackRow)
        contentBox.addView(card)
        // The small import card under it.
        val importCard = PageUi.card(this, palette).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(12), 0, 0) }
        }
        importCard.addView(
            Ui.icon(this, R.drawable.ic_upload, palette.accent, 19),
        )
        importCard.addView(TextView(this).apply {
            text = s.obImportFromFile
            textSize = 14f * scale
            typeface = Fonts.semiBold(this@OnboardingActivity)
            setTextColor(palette.text)
            setPadding(dp(11), 0, 0, 0)
            with(PageUi) { natural() }
        })
        contentBox.addView(importCard)
    }

    private fun dividerWithTop(topDp: Int): View = View(this).apply {
        setBackgroundColor(palette.border)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 1,
        ).apply { setMargins(0, dp(topDp), 0, 0) }
    }

    /**
     * The headline block of slides 2 and 3: the title and body
     * boxes are measured from the real text (v1.5.26), so they
     * grow when the text needs more room - a narrow screen or
     * Large text - and never clip a line. Each box keeps the
     * v1.5.25 minimum (title 76dp, body 100dp, times the text
     * scale): at 411dp with Small text the measured heights sit
     * under the minima, so the boxes stay exactly 76/100dp and
     * the cards sit where they sat in v1.5.25. Both slides
     * share the same block, so their cards still start at
     * exactly the same height.
     */
    private fun headlineBlock(title: String, body: String): LinearLayout {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        // The text width each box measures against: the screen
        // minus the root's 24dp side padding, minus the box's
        // own side padding (title 6dp, body 10dp).
        val contentWidth = resources.displayMetrics.widthPixels - dp(48)
        block.addView(TextView(this).apply {
            text = title
            textSize = 23f * scale
            typeface = Fonts.extraBold(this@OnboardingActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                headlineBoxHeight(
                    title, 23f * scale, 800, 1.3f,
                    contentWidth - dp(12), 0, 76f,
                ),
            )
        })
        block.addView(TextView(this).apply {
            text = body
            textSize = 14.5f * scale
            typeface = Fonts.regular(this@OnboardingActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER_HORIZONTAL
            setLineSpacing(0f, 1.6f)
            setPadding(dp(10), dp(12), dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                headlineBoxHeight(
                    body, 14.5f * scale, 500, 1.6f,
                    contentWidth - dp(20), dp(12), 100f,
                ),
            )
        })
        return block
    }

    /**
     * Height in px of one headline box, measured from the real
     * text in the real Manrope weight (v1.5.26): a StaticLayout
     * with the same typeface, size and line spacing as the
     * TextView that shows it, at the width the TextView will
     * have. The box only has to reach the ink: a line box is
     * (ascent + descent) * mult tall, but its last line ends
     * with empty leading below the descenders, so the height
     * is the last baseline plus the font descent, plus the top
     * padding. Manrope's natural line height is 1.366em, so at
     * Large text a five-line body needs about 181dp, not the
     * 145dp a Small-text line height would suggest. Never below
     * the v1.5.25 minimum ([minDp] times the text scale); a
     * 2dp guard covers px rounding.
     */
    private fun headlineBoxHeight(
        text: String,
        sizeSp: Float,
        weight: Int,
        mult: Float,
        textWidthPx: Int,
        padTopPx: Int,
        minDp: Float,
    ): Int {
        val paint = TextPaint().apply {
            typeface = Fonts.manrope(this@OnboardingActivity, weight)
            textSize = sizeSp * resources.displayMetrics.scaledDensity
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidthPx)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, mult)
            .setIncludePad(true)
            .build()
        val last = layout.lineCount - 1
        val inkBottom = layout.getLineBaseline(last) + layout.getLineDescent(last)
        val needed = padTopPx + inkBottom + dp(2)
        return maxOf(dp((minDp * scale).roundToInt()), needed)
    }

    private fun headline(text: String, topMargin: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 23f * scale
            typeface = Fonts.extraBold(this@OnboardingActivity)
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, topMargin, 0, 0) }
        }

    private fun bodyText(text: String, topMargin: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14.5f * scale
            typeface = Fonts.regular(this@OnboardingActivity)
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.6f)
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, topMargin, 0, 0) }
        }

    /** Marks the guide seen and closes; the dashboard behind
     *  is already built and simply becomes visible. */
    private fun finishGuide() {
        SettingsPrefs.setOnboardingSeen(this, true)
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)
}
