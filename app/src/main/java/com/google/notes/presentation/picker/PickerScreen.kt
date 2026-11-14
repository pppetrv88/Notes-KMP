package com.google.notes.presentation.picker

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.presentation.vault.VaultTrip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerScreen(
    presenter: PickerPresenter,
    onClose: () -> Unit,
    onImported: (Int, Int) -> Unit
) {
    val state by presenter.state.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheme = MaterialTheme.colorScheme

    val allVisibleSelected = state.entries.isNotEmpty() &&
        state.entries.all { it.key in state.selected }

    val mediaPermissions = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        presenter.onPermissions(
            mediaGranted = hasMediaAccess(context),
            filesGranted = hasFilesAccess(),
            mediaPartial = hasPartialMediaAccess(context)
        )
    }

    fun refreshPermissions() {
        presenter.onPermissions(
            mediaGranted = hasMediaAccess(context),
            filesGranted = hasFilesAccess(),
            mediaPartial = hasPartialMediaAccess(context)
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                VaultTrip.end()
                refreshPermissions()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        refreshPermissions()
        presenter.reload()
    }

    BackHandler {
        if (!presenter.back()) onClose()
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.path.lastOrNull()?.name ?: "Добавить в хранилище",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Выбрано: ${state.selected.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (!presenter.back()) onClose() }) {
                        Icon(
                            imageVector = if (state.path.isEmpty()) Icons.Default.Close else Icons.Default.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = presenter::toggleView) {
                        Icon(
                            imageVector = if (state.view == PickerView.GRID) Icons.Default.ViewList else Icons.Default.GridView,
                            contentDescription = "Список или сетка"
                        )
                    }

                    IconButton(
                        onClick = presenter::toggleSelectAll,
                        enabled = state.entries.isNotEmpty()
                    ) {
                        Icon(
                            imageVector = if (allVisibleSelected) Icons.Default.Clear else Icons.Default.CheckCircle,
                            contentDescription = if (allVisibleSelected) "Сбросить выделение" else "Выбрать всё",
                            tint = if (allVisibleSelected) scheme.primary else scheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = scheme.surface, shadowElevation = 8.dp) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(16.dp)
                ) {
                    if (state.importing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Импортировано: ${state.importedCount} · ${state.importingName}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    Button(
                        onClick = { presenter.importSelected(onImported) },
                        enabled = state.selected.isNotEmpty() && !state.importing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Добавить (${state.selected.size})")
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = state.tab == PickerTab.PHOTOS,
                    onClick = { presenter.setTab(PickerTab.PHOTOS) },
                    label = { Text("Фото") }
                )

                FilterChip(
                    selected = state.tab == PickerTab.FILES,
                    onClick = { presenter.setTab(PickerTab.FILES) },
                    label = { Text("Файлы") }
                )
            }

            if (state.tab == PickerTab.PHOTOS && state.path.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.grouping == MediaGrouping.ALL,
                        onClick = { presenter.setGrouping(MediaGrouping.ALL) },
                        label = { Text("Все фото") }
                    )

                    FilterChip(
                        selected = state.grouping == MediaGrouping.ALBUMS,
                        onClick = { presenter.setGrouping(MediaGrouping.ALBUMS) },
                        label = { Text("Альбомы") }
                    )
                }
            }

            if (state.tab == PickerTab.PHOTOS && state.mediaPartial) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.secondaryContainer,
                    contentColor = scheme.onSecondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Доступ только к выбранным фото",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { permissionLauncher.launch(mediaPermissions) }) {
                            Text("Показать все")
                        }
                    }
                }
            }

            if (state.path.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = state.path.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    state.needsPermission -> {
                        PermissionRequest(
                            tab = state.tab,
                            onRequestMedia = { permissionLauncher.launch(mediaPermissions) },
                            onRequestAllFiles = {
                                VaultTrip.begin()

                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )

                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        VaultTrip.end()
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                        }
                                    }
                            },
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    state.loading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    state.error != null -> {
                        Text(
                            text = state.error ?: "",
                            color = scheme.error,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                        )
                    }

                    state.entries.isEmpty() -> {
                        Text(
                            text = "Пусто",
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    state.view == PickerView.GRID -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(104.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(state.entries, key = { it.key }) { entry ->
                                GridTile(
                                    entry = entry,
                                    selected = entry.key in state.selected,
                                    onOpen = { presenter.open(entry) },
                                    onSelect = { presenter.toggleSelection(entry) }
                                )
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.entries, key = { it.key }) { entry ->
                                ListRow(
                                    entry = entry,
                                    selected = entry.key in state.selected,
                                    onOpen = { presenter.open(entry) },
                                    onSelect = { presenter.toggleSelection(entry) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(
    entry: PickerEntry,
    selected: Boolean,
    onOpen: () -> Unit,
    onSelect: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val thumbnail = rememberThumbnail(entry.previewKey, 128)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceVariant)
            .border(
                width = if (selected) 2.dp else 0.dp,
                color = if (selected) scheme.primary else scheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .combinedClickable(onClick = onOpen, onLongClick = onSelect)
    ) {
        if (thumbnail != null) {
            androidx.compose.foundation.Image(
                bitmap = thumbnail.asImageBitmap(),
                contentDescription = entry.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = entryIcon(entry),
                    contentDescription = null,
                    modifier = Modifier.size(34.dp),
                    tint = if (entry.isDirectory) scheme.primary else scheme.onSurfaceVariant
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(scheme.scrim.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        SelectionBadge(
            selected = selected,
            onClick = onSelect,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(
    entry: PickerEntry,
    selected: Boolean,
    onOpen: () -> Unit,
    onSelect: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val thumbnail = rememberThumbnail(entry.previewKey, 64)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surface)
            .combinedClickable(onClick = onOpen, onLongClick = onSelect)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (thumbnail != null) {
                androidx.compose.foundation.Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = entryIcon(entry),
                    contentDescription = null,
                    tint = if (entry.isDirectory) scheme.primary else scheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (entry.isDirectory) "${entry.childCount} элем." else formatSize(entry.sizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }

        SelectionBadge(selected = selected, onClick = onSelect)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectionBadge(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (selected) scheme.primary else scheme.scrim.copy(alpha = 0.3f))
            .combinedClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Выбрано",
                modifier = Modifier.size(16.dp),
                tint = scheme.onPrimary
            )
        }
    }
}

@Composable
private fun PermissionRequest(
    tab: PickerTab,
    onRequestMedia: () -> Unit,
    onRequestAllFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = if (tab == PickerTab.PHOTOS) Icons.Default.Image else Icons.Default.Folder,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = scheme.primary
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = if (tab == PickerTab.PHOTOS) "Нужен доступ к медиа" else "Нужен доступ ко всем файлам",
            style = MaterialTheme.typography.titleMedium
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = if (tab == PickerTab.PHOTOS) {
                "Разрешите чтение фото и видео. Выберите «Разрешить всё», иначе будут видны только отмеченные снимки."
            } else {
                "Для просмотра папок на Android 11+ включите «Доступ ко всем файлам». Хранилище не закроется — вернитесь назад после включения."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = if (tab == PickerTab.PHOTOS) onRequestMedia else onRequestAllFiles,
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(if (tab == PickerTab.PHOTOS) "Разрешить" else "Открыть настройки")
        }
    }
}

private fun entryIcon(entry: PickerEntry) = when {
    entry.isDirectory -> Icons.Default.Folder
    entry.isImage -> Icons.Default.Image
    entry.isVideo -> Icons.Default.Videocam
    else -> Icons.Default.Description
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 Б"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.0f КБ", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f МБ", mb)
    return String.format("%.2f ГБ", mb / 1024.0)
}

private fun granted(context: android.content.Context, permission: String): Boolean {
    return ContextCompat.checkSelfPermission(context, permission) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
}

private fun hasMediaAccess(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= 33) {
        granted(context, Manifest.permission.READ_MEDIA_IMAGES) ||
            granted(context, Manifest.permission.READ_MEDIA_VIDEO) ||
            (Build.VERSION.SDK_INT >= 34 &&
                granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
    } else {
        granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private fun hasPartialMediaAccess(context: android.content.Context): Boolean {
    return Build.VERSION.SDK_INT >= 34 &&
        granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) &&
        !granted(context, Manifest.permission.READ_MEDIA_IMAGES)
}

private fun hasFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= 30) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}