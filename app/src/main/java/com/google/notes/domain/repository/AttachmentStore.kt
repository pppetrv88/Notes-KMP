package com.google.notes.domain.repository

import java.io.InputStream

interface AttachmentStore {

    suspend fun put(input: InputStream): String

    suspend fun open(id: String): InputStream

    suspend fun delete(id: String)
}