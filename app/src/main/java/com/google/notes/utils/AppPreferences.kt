package com.google.notes.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var originalFileAction: OriginalFileAction
        get() {
            val name = prefs.getString(KEY_ORIGINAL_FILE_ACTION, OriginalFileAction.KEEP.name)
            return try {
                OriginalFileAction.valueOf(name ?: OriginalFileAction.KEEP.name)
            } catch (e: Exception) {
                OriginalFileAction.KEEP
            }
        }
        set(value) {
            prefs.edit { putString(KEY_ORIGINAL_FILE_ACTION, value.name) }
        }

    companion object {
        private const val KEY_ORIGINAL_FILE_ACTION = "original_file_action"
    }
}