package com.starwish.teleprompter.ui

/** Only changes presentation. Switching modes never changes the speech cursor. */
internal enum class PromptMode {
    STANDARD, IMMERSIVE, LYRICS;

    fun forCamera(shooting: Boolean) = when {
        this == LYRICS -> LYRICS
        shooting -> IMMERSIVE
        else -> STANDARD
    }
}
