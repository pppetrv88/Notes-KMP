package com.google.notes.presentation.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.notes.data.container.ContainerProbe
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SCAN_FILE_LIMIT = 20_000
private const val SCAN_DEPTH_LIMIT = 8

enum class ContainerPickMode { FILE, FOLDER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContainerFilePickerScreen(
    onBack: () -> Unit,
    onPicked: (File) -> Unit,
    mode: ContainerPickMode = ContainerPickMode.FILE
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val snackbarHostState = remember { SnackbarHostState() }

    val folderMode = mode == ContainerPickMode.FOLDER
    val root = remember { Environment.getExternalStorageDirectory() }

    var hasAccess by remember { mutableStateOf(storageAccess()) }
    var dir by remember { mutableStateOf(root) }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reloadTick by remember { mutableStateOf(0) }

    var onlyContainers by remember { mutableStateOf(true) }
    var filtering by remember { mutableStateOf(false) }
    var visibleFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var scanning by remember { mutableStateOf(false) }
    var scanDone by remember { mutableStateOf(0) }
    var scanFound by remember { mutableStateOf<List<File>>(emptyList()) }
    var scanFinished by remember { mutableStateOf(false) }

    var showNewFolder by remember { mutableStateOf(false) }

    val probes = remember { mutableStateMapOf<String, Boolean>() }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasAccess = storageAccess() }

    LaunchedEffect(dir, hasAccess, reloadTick) {
        if (!hasAccess) return@LaunchedEffect
        loading = true
        val listed = withContext(Dispatchers.IO) {
            runCatching {
                val children = dir.listFiles()?.toList().orEmpty()
                val dirs = children.filter { it.isDirectory && !it.name.startsWith(".") }
                    .sortedBy { it.name.lowercase() }
                val plain = if (folderMode) emptyList() else {
                    children.filter { it.isFile && it.canRead() }.sortedBy { it.name.lowercase() }
                }
                dirs to plain
            }.getOrDefault(emptyList<File>() to emptyList())
        }
        folders = listed.first
        files = listed.second
        loading = false
    }

    LaunchedEffect(files, onlyContainers, folderMode) {
        if (folderMode) {
            visibleFiles = emptyList()
            filtering = false
            return@LaunchedEffect
        }

        if (!onlyContainers) {
            visibleFiles = files
            filtering = false
            return@LaunchedEffect
        }

        filtering = true
        visibleFiles = withContext(Dispatchers.IO) {
            files.filter { file ->
                probes[file.absolutePath] ?: ContainerProbe.isContainer(file)
                    .also { probes[file.absolutePath] = it }
            }
        }
        filtering = false
    }

    fun startScan() {
        scanning = true
        scanFinished = false
        scanDone = 0
        scanFound = emptyList()

        scope.launch {
            val found = mutableListOf<File>()
            var visited = 0

            suspend fun walk(current: File, depth: Int) {
                if (!isActive || depth > SCAN_DEPTH_LIMIT || visited >= SCAN_FILE_LIMIT) return
                val children = withContext(Dispatchers.IO) {
                    runCatching { current.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
                }

                children.forEach { child ->
                    if (!isActive || visited >= SCAN_FILE_LIMIT) return@forEach
                    if (child.name.startsWith(".")) return@forEach

                    if (child.isDirectory) {
                        walk(child, depth + 1)
                    } else {
                        visited++
                        if (visited % 64 == 0) scanDone = visited
                        val ok = withContext(Dispatchers.IO) { ContainerProbe.isContainer(child) }
                        probes[child.absolutePath] = ok
                        if (ok) {
                            found.add(child)
                            scanFound = found.toList()
                        }
                    }
                }
            }

            walk(dir, 0)
            scanDone = visited
            scanning = false
            scanFinished = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = when {
                                folderMode -> "Куда сохранить"
                                dir.absolutePath == root.absolutePath -> "Хранилище устройства"
                                else -> dir.name
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = dir.absolutePath,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        val parent = dir.parentFile
                        if (parent != null && dir.absolutePath != root.absolutePath &&
                            parent.absolutePath.startsWith(root.absolutePath)
                        ) {
                            dir = parent
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    if (folderMode) {
                        IconButton(onClick = { showNewFolder = true }) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = "Новая папка")
                        }
                        IconButton(
                            onClick = {
                                if (dir.canWrite()) {
                                    onPicked(dir)
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("В эту папку нельзя записать")
                                    }
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Выбрать эту папку",
                                tint = scheme.primary
                            )
                        }
                    } else if (scanning) {
                        IconButton(onClick = {
                            scanning = false
                            scanFinished = true
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Остановить поиск")
                        }
                    } else {
                        IconButton(onClick = { startScan() }) {
                            Icon(Icons.Default.TravelExplore, contentDescription = "Искать в подпапках")
                        }
                        IconButton(onClick = { reloadTick++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!hasAccess) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.errorContainer
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Нет доступа к файлам",
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onErrorContainer
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Разрешите доступ к хранилищу, чтобы выбирать папки и файлы контейнеров.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onErrorContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                settingsLauncher.launch(
                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                        }) { Text("Разрешить") }
                    }
                }
                return@Column
            }

            if (folderMode) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.secondaryContainer
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Нажмите ✓, чтобы создать контейнер в этой папке",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSecondaryContainer
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = onlyContainers,
                        onClick = { onlyContainers = true },
                        label = { Text("Контейнеры") }
                    )
                    FilterChip(
                        selected = !onlyContainers,
                        onClick = { onlyContainers = false },
                        label = { Text("Все файлы") }
                    )
                }
            }

            if (!folderMode && (scanning || scanFinished)) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.secondaryContainer
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            text = if (scanning) {
                                "Поиск в подпапках… проверено $scanDone"
                            } else {
                                "Поиск завершён: найдено ${scanFound.size}, проверено $scanDone"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSecondaryContainer
                        )
                        if (scanning) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }

                if (scanFound.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(scanFound, key = { it.absolutePath }) { file ->
                            FoundRow(file = file, onClick = { onPicked(file) })
                        }
                    }
                }
            }

            when {
                loading || filtering -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                    }
                }

                folders.isEmpty() && visibleFiles.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Icon(
                                if (folderMode) Icons.Default.Folder else Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = scheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = when {
                                    folderMode -> "Вложенных папок нет"
                                    onlyContainers -> "В этой папке контейнеров нет"
                                    else -> "Папка пуста"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (folderMode) {
                                    "Можно создать контейнер прямо здесь или сделать новую папку"
                                } else {
                                    "Откройте другую папку или запустите поиск в подпапках"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(folders, key = { "d:" + it.absolutePath }) { folder ->
                            FsRow(
                                title = folder.name,
                                subtitle = if (folder.canWrite()) "Папка" else "Папка · только чтение",
                                isFolder = true,
                                isContainer = false,
                                onClick = { dir = folder }
                            )
                        }

                        if (!folderMode) {
                            items(visibleFiles, key = { "f:" + it.absolutePath }) { file ->
                                val known = probes[file.absolutePath]

                                LaunchedEffect(file.absolutePath) {
                                    if (known == null) {
                                        probes[file.absolutePath] = withContext(Dispatchers.IO) {
                                            ContainerProbe.isContainer(file)
                                        }
                                    }
                                }

                                FsRow(
                                    title = file.name,
                                    subtitle = formatSize(file.length()),
                                    isFolder = false,
                                    isContainer = known == true,
                                    onClick = {
                                        if (known == true || ContainerProbe.isContainer(file)) {
                                            onPicked(file)
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Это не файл контейнера")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolder) {
        NewFolderDialog(
            onDismiss = { showNewFolder = false },
            onCreate = { name ->
                showNewFolder = false
                scope.launch {
                    val created = withContext(Dispatchers.IO) {
                        runCatching {
                            val target = File(dir, name)
                            if (target.exists()) error("Папка уже существует")
                            if (!target.mkdirs()) error("Не удалось создать папку")
                            target
                        }
                    }
                    created
                        .onSuccess {
                            dir = it
                            reloadTick++
                            snackbarHostState.showSnackbar("Папка «$name» создана")
                        }
                        .onFailure {
                            snackbarHostState.showSnackbar(it.message ?: "Не удалось создать папку")
                        }
                }
            }
        )
    }
}

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val valid = name.isNotBlank() && !name.contains('/') && name != "." && name != ".."

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая папка") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Имя папки") },
                singleLine = true,
                isError = name.isNotEmpty() && !valid,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim()) }, enabled = valid) { Text("Создать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun FsRow(
    title: String,
    subtitle: String,
    isFolder: Boolean,
    isContainer: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (isContainer) scheme.tertiaryContainer else scheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when {
                    isFolder -> Icons.Default.Folder
                    isContainer -> Icons.Default.Storage
                    else -> Icons.Default.InsertDriveFile
                },
                contentDescription = null,
                tint = when {
                    isFolder -> scheme.primary
                    isContainer -> scheme.onTertiaryContainer
                    else -> scheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isContainer) scheme.onTertiaryContainer else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isContainer) "Контейнер · $subtitle" else subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isContainer) scheme.onTertiaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FoundRow(file: File, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = scheme.tertiaryContainer
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Storage,
                contentDescription = null,
                tint = scheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onTertiaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    file.parentFile?.absolutePath.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onTertiaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onClick) { Text("Выбрать") }
        }
    }
}

private fun storageAccess(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes Б"
    bytes < 1024 * 1024 -> "${bytes / 1024} КБ"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
}