package com.google.notes.presentation.picker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.notes.data.picker.MediaPickerSource
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.presentation.viewer.rememberAttachmentThumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PhotoSourceTab { DEVICE, VAULT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoPickerScreen(
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit,
    onPicked: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    var tab by remember { mutableStateOf(PhotoSourceTab.DEVICE) }
    var devicePhotos by remember { mutableStateOf<List<PickerEntry>>(emptyList()) }
    var vaultPhotos by remember { mutableStateOf<List<NoteNode>>(emptyList()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var attaching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var hasMediaPermission by remember { mutableStateOf(mediaGranted(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasMediaPermission = mediaGranted(context) }

    val mediaSource = remember { MediaPickerSource(context.contentResolver) }

    LaunchedEffect(tab, hasMediaPermission) {
        loading = true
        error = null
        selectedKey = null

        runCatching {
            when (tab) {
                PhotoSourceTab.DEVICE -> {
                    if (hasMediaPermission) {
                        devicePhotos = withContext(Dispatchers.IO) {
                            mediaSource.roots().filter { it.isImage }
                        }
                    }
                }
                PhotoSourceTab.VAULT -> {
                    vaultPhotos = withContext(Dispatchers.IO) {
                        nodes.observeAll().first().filter {
                            it.type == NodeType.FILE &&
                                    it.mimeType?.startsWith("image/") == true &&
                                    it.attachmentId != null
                        }
                    }
                }
            }
        }.onFailure { error = "Не удалось загрузить фото" }

        loading = false
    }

    fun attach() {
        val key = selectedKey ?: return
        attaching = true

        scope.launch {
            val result = runCatching {
                when (tab) {
                    PhotoSourceTab.DEVICE -> {
                        val entry = devicePhotos.first { it.key == key }
                        withContext(Dispatchers.IO) {
                            mediaSource.open(entry).use { attachments.put(it) }
                        }
                    }
                    PhotoSourceTab.VAULT -> {
                        vaultPhotos.first { it.attachmentId == key }.attachmentId!!
                    }
                }
            }

            attaching = false

            result.onSuccess { onPicked(it) }
                .onFailure { error = "Не удалось прикрепить фото" }
        }
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Фото для геоточки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = scheme.surface, shadowElevation = 8.dp) {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    if (error != null) {
                        Text(error ?: "", color = scheme.error, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                    }

                    Button(
                        onClick = { attach() },
                        enabled = selectedKey != null && !attaching,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (attaching) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(if (tab == PhotoSourceTab.DEVICE) "Импортировать и прикрепить" else "Прикрепить")
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tab == PhotoSourceTab.DEVICE,
                    onClick = { tab = PhotoSourceTab.DEVICE },
                    label = { Text("С устройства") }
                )
                FilterChip(
                    selected = tab == PhotoSourceTab.VAULT,
                    onClick = { tab = PhotoSourceTab.VAULT },
                    label = { Text("Из хранилища") }
                )
            }

            Box(Modifier.fillMaxSize()) {
                when {
                    tab == PhotoSourceTab.DEVICE && !hasMediaPermission -> {
                        Column(
                            Modifier.align(Alignment.Center).padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Image, null, Modifier.size(48.dp), tint = scheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text("Нужен доступ к фото", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = {
                                permissionLauncher.launch(
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                                    } else {
                                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                                    }
                                )
                            }) { Text("Разрешить") }
                        }
                    }

                    loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))

                    tab == PhotoSourceTab.DEVICE -> {
                        if (devicePhotos.isEmpty()) {
                            Text("Фото не найдены", Modifier.align(Alignment.Center), color = scheme.onSurfaceVariant)
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(104.dp),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(devicePhotos, key = { it.key }) { entry ->
                                    val thumb = rememberThumbnail(entry.previewKey, 128)
                                    PhotoTile(
                                        bitmap = thumb,
                                        label = entry.name,
                                        selected = selectedKey == entry.key,
                                        onClick = { selectedKey = if (selectedKey == entry.key) null else entry.key }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        if (vaultPhotos.isEmpty()) {
                            Text(
                                "В хранилище пока нет фото",
                                Modifier.align(Alignment.Center),
                                color = scheme.onSurfaceVariant
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(104.dp),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(vaultPhotos, key = { it.id }) { node ->
                                    val thumb = rememberAttachmentThumbnail(node.attachmentId, attachments, 128)
                                    PhotoTile(
                                        bitmap = thumb,
                                        label = node.title,
                                        selected = selectedKey == node.attachmentId,
                                        onClick = {
                                            val id = node.attachmentId ?: return@PhotoTile
                                            selectedKey = if (selectedKey == id) null else id
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoTile(
    bitmap: android.graphics.Bitmap?,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceVariant)
            .border(
                width = if (selected) 3.dp else 0.dp,
                color = if (selected) scheme.primary else scheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = label,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Image, null, tint = scheme.onSurfaceVariant)
            }
        }

        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(scheme.scrim.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp)
                    .clip(CircleShape).background(scheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = scheme.onPrimary
                )
            }
        }
    }
}

private fun mediaGranted(context: Context): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}