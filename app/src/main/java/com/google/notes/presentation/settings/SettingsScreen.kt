package com.google.notes.presentation.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.notes.data.vault.VaultManager
import com.google.notes.utils.AppPreferences
import com.google.notes.utils.OriginalFileAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenContainers: (() -> Unit)? = null,
    isMainStorage: Boolean = true,
    showOfflineMaps: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    val appPreferences = remember { AppPreferences(context) }
    val manager = remember { VaultManager(context) }

    var showOriginalActionDialog by remember { mutableStateOf(false) }
    var originalAction by remember { mutableStateOf(appPreferences.originalFileAction) }

    var showChangePinDialog by remember { mutableStateOf(false) }
    var changePinBusy by remember { mutableStateOf(false) }
    var changePinError by remember { mutableStateOf<String?>(null) }
    var changePinSuccess by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            item {
                Text(
                    text = "Хранилище",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                )
            }

            if (showOfflineMaps) {
                item {
                    SettingsItem(
                        icon = Icons.Default.Map,
                        title = "Офлайн-карты",
                        description = "Управление загрузкой регионов и графов маршрутов",
                        onClick = onOpenOfflineMaps
                    )
                }
            }

            if (onOpenContainers != null) {
                item {
                    Spacer(Modifier.height(8.dp))
                    SettingsItem(
                        icon = Icons.Default.Storage,
                        title = "Крипто-контейнеры",
                        description = "Создание, подключение и возможности переносимых контейнеров",
                        onClick = onOpenContainers
                    )
                }
            }

            if (isMainStorage) {
                item {
                    Spacer(Modifier.height(8.dp))
                    SettingsItem(
                        icon = Icons.Default.Lock,
                        title = "Сменить PIN основного хранилища",
                        description = "Требуется текущий PIN",
                        onClick = {
                            changePinError = null
                            changePinSuccess = false
                            showChangePinDialog = true
                        }
                    )
                }
            }

            item {
                Spacer(Modifier.height(16.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Удаление оригиналов файлов",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Что делать с файлами на диске после добавления в приложение",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (originalAction) {
                                    OriginalFileAction.KEEP -> "Оставлять на устройстве"
                                    OriginalFileAction.DELETE -> "Удалять после переноса"
                                    OriginalFileAction.SHRED -> "Затирать и удалять (безопасно)"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            TextButton(onClick = { showOriginalActionDialog = true }) {
                                Text("Изменить")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOriginalActionDialog) {
        OriginalActionDialog(
            current = originalAction,
            onSave = { action ->
                appPreferences.originalFileAction = action
                originalAction = action
                showOriginalActionDialog = false
            },
            onDismiss = { showOriginalActionDialog = false }
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            busy = changePinBusy,
            error = changePinError,
            success = changePinSuccess,
            onDismiss = { showChangePinDialog = false },
            onSubmit = { oldPin, newPin ->
                changePinBusy = true
                changePinError = null
                changePinSuccess = false

                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) { manager.changePin(oldPin, newPin) }
                    }

                    changePinBusy = false

                    result
                        .onSuccess {
                            changePinSuccess = true
                        }
                        .onFailure { e ->
                            changePinError = when {
                                e is com.google.notes.data.vault.VaultInvalidPinException ->
                                    "Неверный текущий PIN"
                                else -> e.message ?: "Не удалось сменить PIN"
                            }
                        }
                }
            }
        )
    }
}

@Composable
private fun ChangePinDialog(
    busy: Boolean,
    error: String?,
    success: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var repeatPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Сменить PIN") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = oldPin,
                    onValueChange = { oldPin = it; localError = null },
                    label = { Text("Текущий PIN") },
                    singleLine = true,
                    enabled = !busy && !success,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it; localError = null },
                    label = { Text("Новый PIN") },
                    singleLine = true,
                    enabled = !busy && !success,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = repeatPin,
                    onValueChange = { repeatPin = it; localError = null },
                    label = { Text("Повторите новый PIN") },
                    singleLine = true,
                    enabled = !busy && !success,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                when {
                    success -> {
                        Text(
                            "✅ PIN успешно изменён",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    error != null -> {
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    localError != null -> {
                        Text(
                            localError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (success) {
                TextButton(onClick = onDismiss) { Text("Готово") }
            } else {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        when {
                            oldPin.length < 4 -> localError = "Введите текущий PIN"
                            newPin.length < 4 -> localError = "Новый PIN не короче 4 символов"
                            newPin != repeatPin -> localError = "Новый PIN не совпадает"
                            oldPin == newPin -> localError = "Новый PIN должен отличаться от текущего"
                            else -> onSubmit(oldPin, newPin)
                        }
                    }
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Сменить")
                    }
                }
            }
        },
        dismissButton = {
            if (!success) {
                TextButton(onClick = onDismiss, enabled = !busy) { Text("Отмена") }
            }
        }
    )
}

@Composable
private fun SettingsItem(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )

            Spacer(Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun OriginalActionDialog(
    current: OriginalFileAction,
    onSave: (OriginalFileAction) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Оригиналы после переноса") },
        text = {
            Column {
                listOf(
                    OriginalFileAction.KEEP to "Оставлять на устройстве",
                    OriginalFileAction.DELETE to "Удалять после переноса в хранилище",
                    OriginalFileAction.SHRED to "Затирать (random + zeros) и удалять — безопасно"
                ).forEach { (action, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { selected = action }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == action, onClick = { selected = action })
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}