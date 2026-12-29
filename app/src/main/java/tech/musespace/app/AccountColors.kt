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

/**
 * Deterministic per-account colours. Every account gets a muted dark
 * pastel colour for its initial circle, derived from its slot number
 * so the colour stays stable across renames and restarts.
 */
object AccountColors {

    // Build 50 colour rule: every purple or other-blue avatar
    // slot is exactly the web blue Color.rgb(0, 139, 245), the
    // same accent the 1.6.0 pages use. The non-blue hues stay,
    // so accounts remain distinguishable by colour and the
    // status colours elsewhere (red relogin, green active,
    // orange warning) keep their meaning.
    private val palette = intArrayOf(
        Color.rgb(0, 139, 245),   // web blue (was lavender)
        Color.rgb(0, 139, 245),   // web blue (was steel blue)
        Color.rgb(63, 122, 94),   // green
        Color.rgb(140, 90, 62),   // tan
        Color.rgb(148, 69, 90),   // berry
        Color.rgb(84, 110, 122),  // slate
        Color.rgb(122, 108, 47),  // olive gold
        Color.rgb(0, 139, 245),   // web blue (was indigo)
        Color.rgb(47, 111, 106),  // teal
        Color.rgb(134, 85, 47),   // bronze
        Color.rgb(93, 64, 55),    // cocoa
        Color.rgb(0, 139, 245),   // web blue (was blue grey)
    )

    fun forSlot(slotId: String): Int {
        val number = slotId.filter { it.isDigit() }.toIntOrNull()
        val index = if (number != null) {
            Math.floorMod(number - 1, palette.size)
        } else {
            Math.floorMod(slotId.hashCode(), palette.size)
        }
        return palette[index]
    }

    /** Filled circle drawable in the given colour. */
    fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }
}
