package com.google.notes.domain.repository

import java.io.InputStream

interface PickerSource {

    suspend fun roots(): List<PickerEntry>

    suspend fun children(entry: PickerEntry): List<PickerEntry>

    suspend fun open(entry: PickerEntry): InputStream
}