package com.google.notes.presentation.vault

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.google.notes.presentation.theme.NotesTheme
import com.google.notes.BuildConfig

class VaultActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (!BuildConfig.DEBUG) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        setContent {
            NotesTheme {
                VaultRoot(onExit = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        VaultTrip.end()
    }

    override fun onStop() {
        if (!VaultTrip.isActive()) {
            VaultSession.lock()

            if (!isChangingConfigurations) {
                finish()
            }
        }

        super.onStop()
    }
}