package com.google.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.google.notes.di.AppContainer
import com.google.notes.presentation.theme.NotesTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        AppContainer.init(applicationContext)

        setContent {
            NotesTheme {
                App()
            }
        }
    }
}