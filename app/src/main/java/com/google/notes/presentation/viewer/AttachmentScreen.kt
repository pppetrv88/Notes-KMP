package com.google.notes.presentation.viewer

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentScreen(
    nodeId: Long,
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var node by remember { mutableStateOf<NoteNode?>(null) }
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(nodeId) {
        val loaded = withContext(Dispatchers.IO) { nodes.getNode(nodeId) }
        node = loaded

        val attachmentId = loaded?.attachmentId
        val mime = loaded?.mimeType

        if (attachmentId != null && mime?.startsWith("image/") == true) {
            preview = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, bounds) }

                    var sample = 1
                    while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                        sample *= 2
                    }

                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, options) }
                }.getOrNull()
            }
        }

        loading = false
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = { Text(node?.title ?: "Файл", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                preview != null -> {
                    Image(
                        bitmap = preview!!.asImageBitmap(),
                        contentDescription = node?.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            modifier = Modifier.height(56.dp),
                            tint = scheme.primary
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(node?.title ?: "", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${node?.mimeType ?: "неизвестный тип"} · ${node?.sizeBytes ?: 0} Б",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = RoundedCornerShape(20.dp),
                color = scheme.surface,
                shadowElevation = 6.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (status != null) {
                        Text(
                            text = status ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    Button(
                        onClick = {
                            val current = node ?: return@Button
                            val attachmentId = current.attachmentId ?: return@Button

                            scope.launch {
                                status = "Экспорт…"

                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= 29) {
                                            val values = ContentValues().apply {
                                                put(MediaStore.Downloads.DISPLAY_NAME, current.title)
                                                put(MediaStore.Downloads.MIME_TYPE, current.mimeType ?: "application/octet-stream")
                                            }

                                            val uri = context.contentResolver.insert(
                                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                                values
                                            ) ?: error("Не удалось создать файл")

                                            context.contentResolver.openOutputStream(uri)?.use { output ->
                                                attachments.open(attachmentId).use { it.copyTo(output) }
                                            }

                                            "Сохранено в Загрузки"
                                        } else {
                                            val target = java.io.File(
                                                context.getExternalFilesDir(null),
                                                current.title
                                            )

                                            target.outputStream().use { output ->
                                                attachments.open(attachmentId).use { it.copyTo(output) }
                                            }

                                            "Сохранено: ${target.absolutePath}"
                                        }
                                    }
                                }

                                status = result.getOrElse { "Не удалось экспортировать" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.height(8.dp))
                        Text("Экспорт из хранилища")
                    }
                }
            }
        }
    }
}