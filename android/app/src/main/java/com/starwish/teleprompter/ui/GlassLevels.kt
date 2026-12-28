package com.starwish.teleprompter.ui

internal object GlassLevels {
    const val INK = IcePalette.NAVY and 0xFFFFFF
    const val READ = IcePalette.ICE and 0xFFFFFF
    const val SHADE = 0x041122
    fun next(opacity: Int) = when (opacity) {
        72 -> 56
        56 -> 96
        96 -> 88
        else -> 72
    }
    fun tintAlpha(opacity: Int) = opacity.coerceIn(56, 96) * 255 / 100
    // Add a local reading shade only on the clearest setting.
    fun textShade(opacity: Int) = if (opacity < 72) 92 else 0
}
