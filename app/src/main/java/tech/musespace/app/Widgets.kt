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

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Modern pill switch (v1.2): slim 54x32dp track with a 26dp thumb,
 * replacing the stock SwitchCompat. Tapping asks [onToggle] for the
 * wanted state; the owner decides the final state via [setChecked]
 * (the app-lock row only turns on after the device credential check
 * succeeds, so a tap must not flip the switch by itself).
 */
class PillSwitch(context: Context) : View(context) {

    var checked: Boolean = false
        private set

    /** Fraction 0 (off) .. 1 (on), animated on state changes. */
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    var onToggle: ((Boolean) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(6f, 0f, 2f, 0x55000000)
    }

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setChecked(value: Boolean, animate: Boolean = true) {
        if (checked == value && (fraction == if (value) 1f else 0f)) return
        checked = value
        animator?.cancel()
        val target = if (value) 1f else 0f
        if (!animate) {
            fraction = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(fraction, target).apply {
            duration = 160
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(Ui.dp(context, 54), Ui.dp(context, 32))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val palette = Palette.of(context)
        val w = width.toFloat()
        val h = height.toFloat()
        val trackColor = ArgbEvaluator().evaluate(
            fraction, palette.toggleOff, palette.accent,
        ) as Int
        trackPaint.color = trackColor
        canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, trackPaint)
        val margin = Ui.dp(context, 3).toFloat()
        val thumbR = (h - margin * 2) / 2f
        val travel = w - margin * 2 - thumbR * 2
        val cx = margin + thumbR + travel * fraction
        if (palette.night && !checked) {
            thumbPaint.color = Palette.rgb(0xC9, 0xCC, 0xD4)
        } else {
            thumbPaint.color = Color.WHITE
        }
        canvas.drawCircle(cx, h / 2f, thumbR, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            performClick()
            onToggle?.invoke(!checked)
            return true
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * Themed replacement for the stock AlertDialog (v1.2): rounded card
 * in the app palette, Manrope type, pill buttons (solid blue primary,
 * blue-tint secondary, red primary for destructive actions).
 */
object ThemedDialogs {

    class Handle(val dialog: Dialog) {
        fun dismiss() = dialog.dismiss()
    }

    /**
     * Shows a dialog. [content] is placed between the title/message
     * and the button row. A null [secondaryLabel] renders a single
     * full-width primary pill. Long content scrolls inside a capped
     * area (v1.5.36); the title, message and buttons stay visible.
     */
    fun show(
        activity: android.app.Activity,
        palette: Palette,
        scale: Float,
        title: String,
        message: String? = null,
        messageCentered: Boolean = true,
        content: View? = null,
        primaryLabel: String,
        secondaryLabel: String? = null,
        danger: Boolean = false,
        titleChip: View? = null,
        onPrimary: () -> Unit,
        onSecondary: (() -> Unit)? = null,
    ): Handle {
        val context = activity
        fun dp(v: Int) = Ui.dp(context, v)
        fun ts(base: Float) = base * scale

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(palette.card, 24f, context)
            setPadding(dp(20), dp(22), dp(20), dp(18))
        }
        if (titleChip != null) {
            // Icon chip beside the title (v1.5.18): the title
            // sits next to it, centred against the chip.
            val headRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headRow.addView(titleChip)
            headRow.addView(TextView(context).apply {
                text = title
                textSize = ts(17.5f)
                typeface = Fonts.extraBold(context)
                setTextColor(palette.text)
                letterSpacing = -0.01f
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            })
            card.addView(headRow)
        } else {
            card.addView(TextView(context).apply {
                text = title
                textSize = ts(17.5f)
                typeface = Fonts.extraBold(context)
                setTextColor(palette.text)
                gravity = Gravity.CENTER
                letterSpacing = -0.01f
            })
        }
        if (message != null) {
            card.addView(TextView(context).apply {
                text = message
                textSize = ts(13.5f)
                typeface = Fonts.regular(context)
                setTextColor(palette.textSecondary)
                gravity = if (messageCentered) Gravity.CENTER else Gravity.START
                setLineSpacing(0f, 1.45f)
                setPadding(0, dp(10), 0, 0)
            })
        }
        if (content != null) {
            // Long content scrolls inside a capped area (v1.5.36):
            // the title, the message and the button row stay outside
            // the scroll region, so they are always visible. Short
            // content is unaffected: the scroll view wraps to its own
            // height and never scrolls. The cap is 50% of the screen
            // height, so the whole card (title + content + buttons)
            // stays around 70% of the screen and still reads as a
            // floating card, never a full page.
            val capPx = (context.resources.displayMetrics.heightPixels * 0.50f).toInt()
            val scroll = object : ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val capped = View.MeasureSpec.makeMeasureSpec(capPx, View.MeasureSpec.AT_MOST)
                    super.onMeasure(widthMeasureSpec, capped)
                }
            }.apply {
                isVerticalScrollBarEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, dp(14), 0, 0) }
            }
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                addView(content)
            }
            scroll.addView(wrap)
            card.addView(scroll)
        }

        lateinit var handle: Handle
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(18), 0, 0) }
        }
        if (secondaryLabel != null) {
            val secondary = pillButton(
                context, palette, ts(15f), secondaryLabel,
                palette.iconBoxBg, palette.iconBlue,
            ) {
                handle.dismiss()
                onSecondary?.invoke()
            }
            secondary.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                .apply { setMargins(0, 0, dp(10), 0) }
            buttons.addView(secondary)
        }
        val primary = pillButton(
            context, palette, ts(15f), primaryLabel,
            if (danger) Palette.RED else palette.accent, Color.WHITE,
        ) {
            handle.dismiss()
            onPrimary()
        }
        primary.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        buttons.addView(primary)
        card.addView(buttons)

        dialog.setContentView(card)
        dialog.window?.apply {
            setLayout(
                (context.resources.displayMetrics.widthPixels * 0.88f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        handle = Handle(dialog)
        dialog.show()
        return handle
    }

    private fun pillButton(
        context: Context,
        palette: Palette,
        textSize: Float,
        label: String,
        bg: Int,
        fg: Int,
        action: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        this.textSize = textSize
        typeface = Fonts.bold(context)
        gravity = Gravity.CENTER
        setTextColor(fg)
        background = Ui.rounded(bg, 99f, context)
        onTap { action() }
    }

    /** Text field styled to match the dialogs (rounded, tinted fill). */
    fun input(
        context: Context,
        palette: Palette,
        scale: Float,
        hint: String,
        initial: String = "",
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(initial)
        if (initial.isNotEmpty()) setSelection(text.length)
        textSize = 14.5f * scale
        typeface = Fonts.regular(context)
        setTextColor(palette.text)
        setHintTextColor(palette.textFaint)
        isSingleLine = true
        background = GradientBg.input(palette, context)
        setPadding(Ui.dp(context, 14), Ui.dp(context, 13), Ui.dp(context, 14), Ui.dp(context, 13))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }
}

private object GradientBg {
    fun input(palette: Palette, context: Context): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = Ui.dp(context, 13).toFloat()
            setColor(palette.searchBg)
            setStroke(1, palette.border)
        }
}
