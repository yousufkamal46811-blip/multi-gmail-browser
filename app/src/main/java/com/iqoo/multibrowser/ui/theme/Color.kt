package com.iqoo.multibrowser.ui.theme

import androidx.compose.ui.graphics.Color

val CobaltPrimary = Color(0xFF1E6BFF)
val CobaltPrimaryDark = Color(0xFF60A5FA)
val CobaltContainer = Color(0xFFDBEAFE)
val CobaltContainerDark = Color(0xFF1E3A8A)

val CyanSecondary = Color(0xFF0EA5E9)
val CyanSecondaryDark = Color(0xFF38BDF8)

val EmeraldAccent = Color(0xFF10B981)
val AmberPin = Color(0xFFF59E0B)
val DangerRed = Color(0xFFEF4444)

val SurfaceLight = Color(0xFFF8FAFC)
val SurfaceContainerLight = Color(0xFFFFFFFF)
val SurfaceVariantLight = Color(0xFFEEF2F7)
val OutlineLight = Color(0xFFCBD5E1)
val OnSurfaceLight = Color(0xFF0F172A)
val OnSurfaceMutedLight = Color(0xFF475569)

val SurfaceDark = Color(0xFF0B1120)
val SurfaceContainerDark = Color(0xFF111827)
val SurfaceVariantDark = Color(0xFF1E293B)
val OutlineDark = Color(0xFF334155)
val OnSurfaceDark = Color(0xFFF1F5F9)
val OnSurfaceMutedDark = Color(0xFF94A3B8)

fun parseHexColor(hex: String, fallback: Color = CobaltPrimary): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Throwable) {
        fallback
    }
}
