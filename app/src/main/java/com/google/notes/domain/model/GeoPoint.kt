package com.google.notes.domain.model

data class GeoPoint(
    val id: Long,
    val parentId: Long,
    val name: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    val photoAttachmentId: String? = null,
    val sortOrder: Long,
    val createdAt: Long,
    val updatedAt: Long
)