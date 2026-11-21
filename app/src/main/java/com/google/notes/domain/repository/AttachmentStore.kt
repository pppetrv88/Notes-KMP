package com.google.notes.domain.repository

import android.content.Context
import android.net.Uri
import java.io.InputStream

interface AttachmentStore {

    /** Сохраняет InputStream в хранилище, возвращает ID */
    suspend fun put(input: InputStream): String

    /** Открывает InputStream для чтения файла по ID */
    suspend fun open(id: String): InputStream

    /** Удаляет файл из хранилища по ID */
    suspend fun delete(id: String)

    /**
     * Сохраняет файл из Uri в хранилище.
     * Работает с MediaStore Uri и файловыми Uri.
     * Возвращает ID сохранённого файла.
     */
    suspend fun store(uri: Uri, context: Context): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Не удалось открыть $uri")
        return input.use { put(it) }
    }

    /**
     * Сохраняет InputStream в хранилище (алиас для put).
     * Для единообразия API.
     */
    suspend fun store(input: InputStream): String = put(input)
}