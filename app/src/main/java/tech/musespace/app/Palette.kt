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
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat

/**
 * The MuseSpace design palette, taken from the approved mockups
 * (mockup-musespace-v12 light, v13 dark). Views are built in code, so
 * colours are resolved here from the current uiMode; the light/dark
 * choice itself is applied app-wide through AppCompatDelegate, which
 * keeps the configuration (and therefore this palette) in sync.
 */
class Palette private constructor(
    val night: Boolean,
    val accentDef: AccentDef,
) {

    /** The accent colour itself (v1.5.17): buttons, bars,
     *  switches and highlights across the app draw from this
     *  one value, picked on the Theme page. */
    val accent: Int = accentDef.color
    /** The accent's lighter night-mode form. */
    val accentLight: Int = accentDef.light

    val bg = if (night) rgb(0x12, 0x13, 0x17) else rgb(0xF8, 0xF9, 0xFE)
    val card = if (night) rgb(0x1E, 0x20, 0x26) else Color.WHITE
    val border = if (night) rgb(0x2B, 0x2D, 0x34) else rgb(0xE8, 0xE9, 0xF1)
    val text = if (night) rgb(0xF4, 0xF5, 0xF7) else rgb(0x1F, 0x20, 0x24)
    val textSecondary = if (night) rgb(0x9B, 0xA0, 0xA8) else rgb(0x71, 0x72, 0x7A)
    val textFaint = if (night) rgb(0x7E, 0x82, 0x8C) else rgb(0x8F, 0x90, 0x98)
    val searchBg = if (night) rgb(0x1E, 0x20, 0x26) else rgb(0xE8, 0xE9, 0xF1)
    val chipBg = if (night) rgb(0x23, 0x25, 0x2D) else rgb(0xE8, 0xE9, 0xF1)
    val chipText = if (night) rgb(0xC9, 0xCC, 0xD4) else rgb(0x49, 0x4A, 0x50)
    val storyName = chipText
    val ringGray = if (night) rgb(0x3A, 0x3D, 0x45) else rgb(0xC5, 0xC6, 0xCC)
    val track = if (night) rgb(0x2E, 0x30, 0x38) else rgb(0xE8, 0xE9, 0xF1)
    val pctText = if (night) rgb(0xC9, 0xCC, 0xD4) else rgb(0x49, 0x4A, 0x50)
    /** Soft accent tint badge behind settings/dialog icons
     *  (v1.2): translucent accent, never a plain solid box.
     *  Since v1.5.17 the tint follows the picked accent. */
    val iconBoxBg = Color.argb(
        if (night) 0x3D else 0x29,
        Color.red(accent), Color.green(accent), Color.blue(accent),
    )
    val iconBlue = if (night) accentLight else accent
    val iconBoxRedBg = if (night) rgb(0x3D, 0x1E, 0x24) else rgb(0xFD, 0xEC, 0xEA)
    val pillBg = if (night) rgb(0x2A, 0x2C, 0x33) else rgb(0xE8, 0xE9, 0xF1)
    val pillText = if (night) rgb(0x9B, 0xA0, 0xA8) else rgb(0x71, 0x72, 0x7A)
    val toggleOff = if (night) rgb(0x3A, 0x3D, 0x45) else rgb(0xD4, 0xD6, 0xDD)
    val btnLightBg = iconBoxBg
    val btnLightText = iconBlue
    val gantiBlue = iconBlue
    val gearIcon = if (night) rgb(0xE8, 0xE9, 0xF1) else rgb(0x1F, 0x20, 0x24)
    val grab = if (night) rgb(0x3A, 0x3D, 0x45) else rgb(0xD4, 0xD6, 0xDD)

    /** Session-ended banner on the account card (v1.5.17): the
     *  pink fill is [iconBoxRedBg]; the frame and the two text
     *  tones live here so the card draws the banner in one go. */
    val bannerBorder = if (night) rgb(0x8A, 0x3A, 0x3E) else rgb(0xF0, 0xB3, 0xB6)
    val bannerText = if (night) rgb(0xFF, 0x9D, 0xA1) else rgb(0xE5, 0x48, 0x4D)
    val bannerTextSoft = if (night) rgb(0xD8, 0x9A, 0x8E) else rgb(0xB3, 0x54, 0x3F)

    /** Amber chip on the per-account lock screen (v1.5.17). */
    val lockChipBg = if (night) rgb(0x3D, 0x2E, 0x14) else rgb(0xFF, 0xF4, 0xE0)
    val lockChipText = if (night) rgb(0xF2, 0xB2, 0x5C) else rgb(0xB9, 0x7A, 0x0B)

    /** Card surface with the mockup's 16dp radius and hairline border. */
    fun cardDrawable(context: Context, radiusDp: Float = 16f, fill: Int = card): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Ui.dp(context, radiusDp).toFloat()
            setColor(fill)
            setStroke(1, border)
        }

    companion object {
        val BLUE = rgb(0x00, 0x82, 0xFB)
        val GREEN = rgb(0x22, 0xA3, 0x55)
        val ORANGE = rgb(0xE8, 0x63, 0x39)
        val RED = rgb(0xED, 0x32, 0x41)
        val WHITE: Int = Color.WHITE

        fun rgb(r: Int, g: Int, b: Int): Int = Color.rgb(r, g, b)

        fun of(context: Context): Palette {
            val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val key = SettingsPrefs.accent(context)
            val def = if (key == SettingsPrefs.ACCENT_CUSTOM) {
                Accents.customDef(SettingsPrefs.customAccentColor(context))
            } else {
                Accents.byKey(key)
            }
            return Palette(night, def)
        }
    }
}

/**
 * One accent colour choice (v1.5.17): the stored key, the
 * colour used on light surfaces, and its lighter form for
 * dark surfaces. Blue is the Muse blue the app always used.
 */
data class AccentDef(val key: String, val color: Int, val light: Int)

/** The accent choices of the Theme page: five in v1.5.17,
 *  ten since v1.5.18, plus the owner's own custom colour.
 *  The ten shades were retuned in v1.5.19 (the owner's
 *  order: no two may look near the same), spreading hue and
 *  lightness apart: purple is a vivid violet now, green a
 *  clear mid green, orange a bright orange, cyan a light
 *  sky blue, and teal a bright mint, so green and teal,
 *  purple and indigo, and blue and cyan read as clearly
 *  different colours. The stored keys never changed. */
object Accents {

    val ALL: List<AccentDef> = listOf(
        AccentDef(
            SettingsPrefs.ACCENT_BLUE,
            Palette.rgb(0x00, 0x82, 0xFB), Palette.rgb(0x5E, 0xA9, 0xFF),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_PURPLE,
            Palette.rgb(0xA8, 0x55, 0xF7), Palette.rgb(0xC0, 0x84, 0xFC),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_GREEN,
            Palette.rgb(0x16, 0xA3, 0x4A), Palette.rgb(0x4A, 0xDE, 0x80),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_ORANGE,
            Palette.rgb(0xF9, 0x73, 0x16), Palette.rgb(0xFB, 0x92, 0x3C),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_RED,
            Palette.rgb(0xE5, 0x48, 0x4D), Palette.rgb(0xFF, 0x84, 0x89),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_PINK,
            Palette.rgb(0xEC, 0x48, 0x99), Palette.rgb(0xF7, 0x7F, 0xB8),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_CYAN,
            Palette.rgb(0x38, 0xBD, 0xF8), Palette.rgb(0x7D, 0xD3, 0xFC),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_YELLOW,
            Palette.rgb(0xD9, 0xA4, 0x04), Palette.rgb(0xF2, 0xC9, 0x4C),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_INDIGO,
            Palette.rgb(0x63, 0x66, 0xF1), Palette.rgb(0x9A, 0x9C, 0xFF),
        ),
        AccentDef(
            SettingsPrefs.ACCENT_TEAL,
            Palette.rgb(0x2D, 0xD4, 0xBF), Palette.rgb(0x5E, 0xEA, 0xD4),
        ),
    )

    fun byKey(key: String): AccentDef =
        ALL.firstOrNull { it.key == key } ?: ALL[0]

    /**
     * The custom accent (v1.5.18): the def for the colour the
     * owner picked himself. The night form is the same colour
     * blended a third of the way toward white, so it stays
     * readable on dark surfaces.
     */
    fun customDef(color: Int): AccentDef {
        fun lift(channel: Int) = channel + (255 - channel) / 3
        val light = Palette.rgb(
            lift(Color.red(color)), lift(Color.green(color)),
            lift(Color.blue(color)),
        )
        return AccentDef(SettingsPrefs.ACCENT_CUSTOM, color, light)
    }

    /** The label colours (feature: account labels, v1.5.17):
     *  the original five hues, pinned here in code so an
     *  existing label never changes colour, not even when
     *  the accent list is retuned (as it was in v1.5.19);
     *  a label's colour is picked from its text hash, so
     *  the same label always wears the same one. */
    fun labelColor(label: String): Int {
        val hues = listOf(
            Palette.rgb(0x00, 0x82, 0xFB), Palette.rgb(0x8B, 0x5C, 0xF6),
            Palette.rgb(0x1F, 0x9D, 0x57), Palette.rgb(0xE8, 0x91, 0x2D),
            Palette.rgb(0xE5, 0x48, 0x4D),
        )
        val index = Math.floorMod(label.trim().lowercase().hashCode(), hues.size)
        return hues[index]
    }
}

/** Manrope, bundled in assets, with per-weight instances cached. */
object Fonts {

    private var base: Typeface? = null
    private val cache = HashMap<Int, Typeface>()

    private fun base(context: Context): Typeface {
        base?.let { return it }
        val created = Typeface.createFromAsset(
            context.applicationContext.assets, "fonts/Manrope.ttf",
        )
        base = created
        return created
    }

    /**
     * Weight-aware Manrope. The bundled file is a variable font
     * (wght axis 200-800) whose DEFAULT instance is ExtraLight
     * (wght 200). The old implementation used
     * Typeface.create(base, weight, italic), which does not drive
     * the variation axis of an asset-loaded variable font: every
     * weight collapsed back to the 200 default, so titles,
     * headings and body text all rendered ExtraLight - the "thin,
     * doesn't fit" look reported on v1.3.1. The fix builds each
     * weight with Typeface.Builder + setFontVariationSettings,
     * which sets the wght axis directly; Typeface.create stays as
     * a fallback if the builder ever fails.
     */
    fun manrope(context: Context, weight: Int): Typeface {
        cache[weight]?.let { return it }
        val tf = buildWeighted(context, weight)
            ?: Typeface.create(base(context), weight, false)
        cache[weight] = tf
        return tf
    }

    private fun buildWeighted(context: Context, weight: Int): Typeface? =
        try {
            Typeface.Builder(
                context.applicationContext.assets, "fonts/Manrope.ttf",
            )
                .setFontVariationSettings("'wght' $weight")
                .build()
        } catch (_: Exception) {
            null
        }

    fun regular(context: Context): Typeface = manrope(context, 500)
    fun semiBold(context: Context): Typeface = manrope(context, 600)
    fun bold(context: Context): Typeface = manrope(context, 700)
    fun extraBold(context: Context): Typeface = manrope(context, 800)
}

/** Small shared view helpers for the code-built screens. */
object Ui {

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()

    /** Loads a stroke icon drawable tinted to [color]. */
    fun icon(context: Context, resId: Int, color: Int, sizeDp: Int): ImageView {
        val drawable: Drawable = ContextCompat.getDrawable(context, resId)!!.mutate()
        drawable.setTint(color)
        return ImageView(context).apply {
            setImageDrawable(drawable)
            layoutParams = android.view.ViewGroup.LayoutParams(
                dp(context, sizeDp), dp(context, sizeDp),
            )
        }
    }

    /** Centre-crops [source] to a square and masks it into a circle. */
    fun circleBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val side = minOf(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val square = Bitmap.createBitmap(source, left, top, side, side)
        val scaled = if (square.width != sizePx) {
            Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        } else {
            square
        }
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = Path().apply {
            addCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, Path.Direction.CCW)
        }
        canvas.clipPath(path)
        canvas.drawBitmap(scaled, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Filled circle drawable (avatar initials, dots). */
    fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** Ring (hollow circle) drawable used by the story rail. */
    fun ring(color: Int, strokeDp: Int, context: Context): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(dp(context, strokeDp), color)
        }

    fun rounded(color: Int, radiusDp: Float, context: Context): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(color)
        }

    /** Filled rounded rect with an outline (the label filter
     *  chip when no label is picked, v1.5.21). */
    fun roundedOutline(
        fillColor: Int,
        strokeColor: Int,
        radiusDp: Float,
        context: Context,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, radiusDp).toFloat()
        setColor(fillColor)
        setStroke(dp(context, 1), strokeColor)
    }

    /** The app's single selection mark (v1.5.21): an
     *  accent-filled circle with a white check, in the accent
     *  colour of the current theme. [sizeDp] is the circle's
     *  diameter; the check inside scales with it, matching the
     *  proportions of the bulk-selection box. */
    fun checkCircle(context: Context, palette: Palette, sizeDp: Int = 20): View =
        FrameLayout(context).apply {
            background = circle(palette.accent)
            layoutParams = FrameLayout.LayoutParams(
                dp(context, sizeDp), dp(context, sizeDp), Gravity.CENTER,
            )
            val checkSize = (sizeDp * 14 + 12) / 24
            addView(icon(context, R.drawable.ic_check, Color.WHITE, checkSize).apply {
                layoutParams = FrameLayout.LayoutParams(
                    dp(context, checkSize), dp(context, checkSize), Gravity.CENTER,
                )
            })
        }

    /**
     * Build 87: pads [view] once by the larger of the system
     * bars and the display cutout on each side, and by the
     * larger of the navigation bar and the IME at the bottom,
     * while the view's own background keeps filling the whole
     * window edge-to-edge. max(), never a sum: the IME inset
     * already spans the navigation-bar area, so adding both
     * would double-pad and push content too far up (verdict
     * GPT+ 25 Dec 17:43 WIB). The view's own starting padding
     * is captured once, so repeated inset deliveries replace
     * the padding instead of accumulating it. Call after
     * WindowCompat.setDecorFitsSystemWindows(window, false);
     * with decor fitting the system windows the same space
     * would be reserved twice.
     *
     * [bottom] is kept only so existing call sites compile.
     * Build 86 passed bottom=false for the WebView session,
     * which left the login button and chat composer under
     * the navigation bar and keyboard; build 87 always
     * insets the bottom, so that call site is fixed here
     * even before the session screen itself is touched.
     */
    fun applySystemBarInsets(view: View, bottom: Boolean = true) {
        val initialLeft = view.paddingLeft
        val initialTop = view.paddingTop
        val initialRight = view.paddingRight
        val initialBottom = view.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout(),
            )
            val ime = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(
                initialLeft + bars.left,
                initialTop + bars.top,
                initialRight + bars.right,
                initialBottom + maxOf(bars.bottom, ime.bottom),
            )
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(view)
    }

    fun outline(color: Int, radiusDp: Float, widthDp: Float, context: Context): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(context, widthDp), color)
        }
}

/** Applies a click listener and returns the view, for chaining. */
fun <T : View> T.onTap(block: () -> Unit): T {
    isClickable = true
    isFocusable = true
    setOnClickListener { block() }
    return this
}
