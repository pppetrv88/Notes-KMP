package com.google.notes.presentation.vault

object VaultTrip {

    private const val WINDOW_MILLIS = 120_000L

    @Volatile
    private var until: Long = 0L

    fun begin() {
        until = System.currentTimeMillis() + WINDOW_MILLIS
    }

    fun end() {
        until = 0L
    }

    fun isActive(): Boolean {
        return until > System.currentTimeMillis()
    }
}