package com.google.notes.presentation.settings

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.notes.data.container.ContainerCapabilities
import com.google.notes.data.container.ContainerDescriptor
import com.google.notes.data.container.ContainerRegistry
import com.google.notes.data.vault.VaultManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class CreateDraft(defaultDir: String) {
    var label by mutableStateOf("")
    var pin by mutableStateOf("")
    var pinRepeat by mutableStateOf("")
    var dir by mutableStateOf(defaultDir)
    var allowNotes by mutableStateOf(false)
    var allowGeo by mutableStateOf(false)

    fun reset(defaultDir: String) {
        label = ""
        pin = ""
        pinRepeat = ""
        dir = defaultDir
        allowNotes = false
        allowGeo = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContainersScreen(
    isMainStorage: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val snackbarHostState = remember { SnackbarHostState() }
    val registry = remember { ContainerRegistry(context) }
    val manager = remember { VaultManager(context) }
    val defaultDir = remember { registry.defaultDir().absolutePath }
    val draft = remember { CreateDraft(defaultDir) }

    var items by remember { mutableStateOf<List<ContainerDescriptor>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    var showCreate by remember { mutableStateOf(false) }
    var pickingFile by remember { mutableStateOf(false) }
    var pickingFolder by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var editTarget by remember { mutableStateOf<ContainerDescriptor?>(null) }
    var detachTarget by remember { mutableStateOf<ContainerDescriptor?>(null) }

    fun reload() {
        items = registry.list()
    }

    LaunchedEffect(Unit) { reload() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Крипто-контейнеры") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                        }
                    }
                )
            },
            floatingActionButton = {
                if (isMainStorage && !busy) {
                    ExtendedFloatingActionButton(
                        onClick = { showCreate = true },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("Создать") },
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary
                    )
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isMainStorage) scheme.secondaryContainer else scheme.errorContainer
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Storage,
                            contentDescription = null,
                            tint = if (isMainStorage) scheme.onSecondaryContainer else scheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (isMainStorage) {
                                "Контейнер — один файл без опознавательного расширения. Приложение узнаёт его по внутренней сигнатуре, поэтому имя может быть любым."
                            } else {
                                "Управление контейнерами доступно только из основного хранилища."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isMainStorage) scheme.onSecondaryContainer else scheme.onErrorContainer
                        )
                    }
                }

                if (busy) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isMainStorage) {
                        item {
                            TextButton(onClick = { pickingFile = true }) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Подключить существующий файл")
                            }
                        }
                    }

                    if (items.isEmpty()) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Контейнеров пока нет",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(items, key = { it.id }) { descriptor ->
                            ContainerCard(
                                descriptor = descriptor,
                                manageable = isMainStorage,
                                onConfigure = { editTarget = descriptor },
                                onDetach = { detachTarget = descriptor }
                            )
                        }
                    }
                }
            }
        }

        if (pickingFile) {
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                ContainerFilePickerScreen(
                    mode = ContainerPickMode.FILE,
                    onBack = { pickingFile = false },
                    onPicked = { file ->
                        pendingFile = file
                        pickingFile = false
                    }
                )
            }
        }

        if (pickingFolder) {
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                ContainerFilePickerScreen(
                    mode = ContainerPickMode.FOLDER,
                    onBack = {
                        pickingFolder = false
                        showCreate = true
                    },
                    onPicked = { folder ->
                        draft.dir = folder.absolutePath
                        pickingFolder = false
                        showCreate = true
                    }
                )
            }
        }
    }

    if (showCreate) {
        CreateContainerDialog(
            draft = draft,
            onDismiss = { showCreate = false },
            onPickFolder = {
                showCreate = false
                pickingFolder = true
            },
            onCreate = {
                showCreate = false
                busy = true
                scope.launch {
                    // Проверяем, не используется ли PIN другим хранилищем
                    val pinFree = withContext(Dispatchers.IO) {
                        manager.isPinAvailable(draft.pin)
                    }

                    if (!pinFree) {
                        busy = false
                        showCreate = true
                        snackbarHostState.showSnackbar("Этот PIN уже используется другим хранилищем")
                        return@launch
                    }

                    val result = withContext(Dispatchers.IO) {
                        registry.create(
                            label = draft.label,
                            pin = draft.pin,
                            dir = File(draft.dir),
                            capabilities = ContainerCapabilities(draft.allowNotes, draft.allowGeo)
                        )
                    }
                    busy = false
                    result
                        .onSuccess {
                            reload()
                            draft.reset(defaultDir)
                            snackbarHostState.showSnackbar("Контейнер «${it.label}» создан")
                        }
                        .onFailure {
                            showCreate = true
                            snackbarHostState.showSnackbar(it.message ?: "Не удалось создать")
                        }
                }
            }
        )
    }

    val attachFile = pendingFile
    if (attachFile != null) {
        AttachPinDialog(
            file = attachFile,
            onDismiss = { pendingFile = null },
            onAttach = { pin, label ->
                pendingFile = null
                busy = true
                scope.launch {
                    // Проверяем, не используется ли PIN другим хранилищем
                    val pinFree = withContext(Dispatchers.IO) {
                        manager.isPinAvailable(pin)
                    }

                    if (!pinFree) {
                        busy = false
                        snackbarHostState.showSnackbar("Этот PIN уже используется другим хранилищем")
                        return@launch
                    }

                    val result = withContext(Dispatchers.IO) { registry.attach(attachFile, pin, label) }
                    busy = false
                    result
                        .onSuccess {
                            reload()
                            snackbarHostState.showSnackbar("Подключён «${it.label}»")
                        }
                        .onFailure {
                            snackbarHostState.showSnackbar("Не удалось подключить: неверный PIN")
                        }
                }
            }
        )
    }

    val editing = editTarget
    if (editing != null) {
        CapabilitiesDialog(
            descriptor = editing,
            onDismiss = { editTarget = null },
            onSave = { pin, caps, newLabel ->
                editTarget = null
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        registry.updateCapabilities(editing.id, pin, caps)
                    }
                    busy = false
                    result
                        .onSuccess {
                            if (newLabel.isNotBlank() && newLabel != editing.label) {
                                registry.rename(editing.id, newLabel)
                            }
                            reload()
                            snackbarHostState.showSnackbar("Настройки контейнера сохранены")
                        }
                        .onFailure { snackbarHostState.showSnackbar("Неверный PIN контейнера") }
                }
            }
        )
    }

    val detaching = detachTarget
    if (detaching != null) {
        DetachDialog(
            descriptor = detaching,
            onDismiss = { detachTarget = null },
            onConfirm = { deleteFile ->
                detachTarget = null
                scope.launch {
                    withContext(Dispatchers.IO) { registry.detach(detaching.id, deleteFile) }
                    reload()
                    snackbarHostState.showSnackbar(
                        if (deleteFile) "Контейнер удалён" else "Контейнер отключён, файл сохранён"
                    )
                }
            }
        )
    }
}

@Composable
private fun ContainerCard(
    descriptor: ContainerDescriptor,
    manageable: Boolean,
    onConfigure: () -> Unit,
    onDetach: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val available = descriptor.file.exists()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Storage,
                    contentDescription = null,
                    tint = if (available) scheme.primary else scheme.error,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        descriptor.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        descriptor.file.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CapChip("Файлы", true, Icons.Default.FolderOpen)
                CapChip("Заметки", descriptor.capabilities.allowNotes, Icons.Default.Description)
                CapChip("Геоточки", descriptor.capabilities.allowGeo, Icons.Default.Place)
            }

            if (!available) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Файл недоступен — проверьте внешнюю папку",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.error
                )
            }

            if (manageable) {
                Spacer(Modifier.height(6.dp))
                Row {
                    TextButton(onClick = onConfigure) {
                        Icon(Icons.Default.Settings, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Настроить")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onDetach) {
                        Icon(Icons.Default.Delete, null, Modifier.size(16.dp), tint = scheme.error)
                        Spacer(Modifier.width(6.dp))
                        Text("Отключить", color = scheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun CapChip(
    label: String,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) scheme.secondaryContainer else scheme.surfaceVariant
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = if (enabled) scheme.onSecondaryContainer else scheme.onSurfaceVariant
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) scheme.onSecondaryContainer else scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CreateContainerDialog(
    draft: CreateDraft,
    onDismiss: () -> Unit,
    onPickFolder: () -> Unit,
    onCreate: () -> Unit
) {
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый контейнер") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = { draft.label = it; error = null },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = draft.pin,
                    onValueChange = { draft.pin = it; error = null },
                    label = { Text("PIN контейнера") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = draft.pinRepeat,
                    onValueChange = { draft.pinRepeat = it; error = null },
                    label = { Text("Повторите PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "Папка размещения",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            draft.dir,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Выбрать папку…")
                        }
                    }
                }

                CapabilityToggle("Разрешить заметки", draft.allowNotes) { draft.allowNotes = it }
                CapabilityToggle("Разрешить геоточки", draft.allowGeo) { draft.allowGeo = it }

                Text(
                    "Файл получит нейтральное имя вида cache_….bin. Расширение можно позже сменить вручную — приложение опознаёт контейнер по сигнатуре.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (error != null) {
                    Text(
                        error ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val target = File(draft.dir)
                when {
                    draft.label.isBlank() -> error = "Укажите название"
                    draft.pin.length < 4 -> error = "PIN не короче 4 символов"
                    draft.pin != draft.pinRepeat -> error = "PIN не совпадает"
                    draft.dir.isBlank() -> error = "Выберите папку"
                    !target.exists() && !target.mkdirs() -> error = "Папка недоступна"
                    !target.canWrite() -> error = "В эту папку нельзя записать"
                    else -> onCreate()
                }
            }) { Text("Создать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun AttachPinDialog(
    file: File,
    onDismiss: () -> Unit,
    onAttach: (String, String?) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var label by remember { mutableStateOf(file.nameWithoutExtension) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подключить контейнер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    file.absolutePath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it; error = null },
                    label = { Text("PIN контейнера") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Название в списке") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (pin.length < 4) error = "Введите PIN" else onAttach(pin, label.ifBlank { null })
            }) { Text("Подключить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun CapabilitiesDialog(
    descriptor: ContainerDescriptor,
    onDismiss: () -> Unit,
    onSave: (String, ContainerCapabilities, String) -> Unit
) {
    var label by remember { mutableStateOf(descriptor.label) }
    var allowNotes by remember { mutableStateOf(descriptor.capabilities.allowNotes) }
    var allowGeo by remember { mutableStateOf(descriptor.capabilities.allowGeo) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки контейнера") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                CapabilityToggle("Разрешить заметки", allowNotes) { allowNotes = it }
                CapabilityToggle("Разрешить геоточки", allowGeo) { allowGeo = it }

                Text(
                    "Отключение не удаляет уже созданные записи — они останутся в контейнере.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it; error = null },
                    label = { Text("PIN контейнера для подтверждения") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (pin.length < 4) error = "Введите PIN"
                else onSave(pin, ContainerCapabilities(allowNotes, allowGeo), label)
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun DetachDialog(
    descriptor: ContainerDescriptor,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    var deleteFile by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Отключить контейнер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "«${descriptor.label}» исчезнет из списка. Файл можно оставить для подключения на другом устройстве.",
                    style = MaterialTheme.typography.bodyMedium
                )
                CapabilityToggle("Удалить файл с диска", deleteFile) { deleteFile = it }
                if (deleteFile) {
                    Text(
                        "Данные будут потеряны безвозвратно.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteFile) }) {
                Text(
                    if (deleteFile) "Удалить" else "Отключить",
                    color = if (deleteFile) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun CapabilityToggle(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}