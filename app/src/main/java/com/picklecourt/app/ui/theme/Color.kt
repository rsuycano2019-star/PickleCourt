package com.picklecourt.app.ui.theme

import androidx.compose.ui.graphics.Color

// Surfaces
val Charcoal = Color(0xFF111418)
val Slate = Color(0xFF1A1F26)
val SurfaceElevated = Color(0xFF232A33)
val SurfaceHigh = Color(0xFF2C3540)
val OutlineGray = Color(0xFF3A4552)
val OutlineSoft = Color(0xFF2A323C)

// Accents
val Volt = Color(0xFFC6FF00)
val VoltDim = Color(0xFF3A4A00)
val Emerald = Color(0xFF10B981)
val Sky = Color(0xFF38BDF8)
val Amber = Color(0xFFFFB020)
val Danger = Color(0xFFFF5A5F)

// Text
val TextPrimary = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFFAAB4C0)
val TextMuted = Color(0xFF6B7684)

// Semantic
val TeamAColor = Volt
val TeamBColor = Sky
val ServeGold = Amber

/** Avatar accent choices for players (ARGB longs, stored in Room). */
val PlayerColorChoices: List<Long> = listOf(
    0xFFC6FF00, 0xFF10B981, 0xFF38BDF8, 0xFFFFB020, 0xFFFF5A5F,
    0xFFA78BFA, 0xFFF472B6, 0xFF2DD4BF, 0xFFFB923C, 0xFFE2E8F0
)

fun Long.toColor(): Color = Color(this.toInt())
