package com.google.notes.presentation.geo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.notes.domain.model.GeoPhotos
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.presentation.picker.PhotoPickerScreen
import com.google.notes.presentation.viewer.PhotoViewerDialog
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private enum class InputMode { MAP, MANUAL }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoPointPickerScreen(
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onConfirm: (String, Double, Double, String, String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme

    var inputMode by remember { mutableStateOf(InputMode.MAP) }
    var selectedLat by remember { mutableStateOf<Double?>(null) }
    var selectedLon by remember { mutableStateOf<Double?>(null) }
    var cameraRequest by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var manualCoordsText by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }
    var isLocating by remember { mutableStateOf(false) }

    var photoIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showPhotoPicker by remember { mutableStateOf(false) }
    var showPhotoViewer by remember { mutableStateOf(false) }
    var viewerIndex by remember { mutableIntStateOf(0) }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> hasLocationPermission = result.values.any { it } }

    LaunchedEffect(inputMode, selectedLat, selectedLon) {
        val lat = selectedLat
        val lon = selectedLon

        if (inputMode == InputMode.MANUAL && lat != null && lon != null) {
            manualCoordsText = "%.6f, %.6f".format(Locale.US, lat, lon)
        }
    }

    fun select(lat: Double, lon: Double, moveCamera: Boolean) {
        selectedLat = lat
        selectedLon = lon
        manualError = null
        if (moveCamera) cameraRequest++
    }

    fun requestLocation() {
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }

        isLocating = true
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancellation = CancellationTokenSource()

        scope.launch {
            try {
                @Suppress("MissingPermission")
                val location = client.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cancellation.token
                ).await()

                if (location != null) {
                    select(location.latitude, location.longitude, moveCamera = true)
                    snackbarHostState.showSnackbar("Местоположение определено")
                } else {
                    snackbarHostState.showSnackbar("Не удалось определить местоположение")
                }
            } catch (e: Exception) {
                snackbarHostState.showSnackbar("Ошибка: ${e.message}")
            } finally {
                isLocating = false
                cancellation.cancel()
            }
        }
    }

    fun pasteFromClipboard() {
        val parsed = CoordinateParser.parseFromClipboard(context)

        if (parsed == null) {
            scope.launch { snackbarHostState.showSnackbar("Не удалось распознать координаты") }
            return
        }

        select(parsed.latitude, parsed.longitude, moveCamera = true)
        manualCoordsText = "%.6f, %.6f".format(Locale.US, parsed.latitude, parsed.longitude)
        scope.launch { snackbarHostState.showSnackbar("Координаты вставлены") }
    }

    fun copyCoordinates() {
        val lat = selectedLat ?: return
        val lon = selectedLon ?: return

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText("Координаты", "%.6f, %.6f".format(Locale.US, lat, lon))
        )

        scope.launch { snackbarHostState.showSnackbar("Координаты скопированы") }
    }

    fun confirm() {
        val lat = selectedLat ?: return
        val lon = selectedLon ?: return
        val name = title.trim().ifEmpty { "%.6f, %.6f".format(Locale.US, lat, lon) }

        onConfirm(name, lat, lon, description.trim(), GeoPhotos.encode(photoIds))
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Добавить геоточку") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenOfflineMaps) {
                            Icon(Icons.Default.Map, contentDescription = "Офлайн-карты")
                        }
                        IconButton(
                            onClick = { copyCoordinates() },
                            enabled = selectedLat != null
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Копировать координаты")
                        }
                        IconButton(onClick = { pasteFromClipboard() }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Вставить координаты")
                        }
                    }
                )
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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = inputMode == InputMode.MAP,
                        onClick = { inputMode = InputMode.MAP },
                        label = { Text("Карта") },
                        leadingIcon = {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    )

                    FilterChip(
                        selected = inputMode == InputMode.MANUAL,
                        onClick = { inputMode = InputMode.MANUAL },
                        label = { Text("Вручную") },
                        leadingIcon = {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    )
                }

                if (inputMode == InputMode.MAP) {
                    Box(modifier = Modifier.weight(1f)) {
                        GeoMapView(
                            latitude = selectedLat,
                            longitude = selectedLon,
                            cameraRequest = cameraRequest,
                            onClick = { lat, lon -> select(lat, lon, moveCamera = false) },
                            modifier = Modifier.fillMaxSize()
                        )

                        FloatingActionButton(
                            onClick = { requestLocation() },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp),
                            containerColor = scheme.primaryContainer
                        ) {
                            if (isLocating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.MyLocation, contentDescription = "Моё местоположение")
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                    ) {
                        OutlinedTextField(
                            value = manualCoordsText,
                            onValueChange = {
                                manualCoordsText = it
                                manualError = null
                            },
                            label = { Text("Координаты") },
                            placeholder = { Text("55.7558, 37.6173") },
                            isError = manualError != null,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )

                        if (manualError != null) {
                            Text(
                                text = manualError ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.error
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { requestLocation() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("GPS")
                            }

                            Button(
                                onClick = { pasteFromClipboard() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Вставить")
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = {
                                val parsed = CoordinateParser.parse(manualCoordsText)

                                if (parsed == null) {
                                    manualError = "Не удалось распознать координаты"
                                } else {
                                    select(parsed.latitude, parsed.longitude, moveCamera = true)
                                    scope.launch { snackbarHostState.showSnackbar("Координаты применены") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Применить координаты")
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = scheme.surface,
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (selectedLat == null) scheme.onSurfaceVariant else scheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = selectedLat?.let { lat ->
                                    selectedLon?.let { lon -> "%.6f, %.6f".format(Locale.US, lat, lon) }
                                } ?: "Точка не выбрана",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selectedLat == null) scheme.onSurfaceVariant else scheme.primary
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        GeoPhotoStrip(
                            photoIds = photoIds,
                            attachments = attachments,
                            tileSize = 56.dp,
                            onOpen = { index ->
                                viewerIndex = index
                                showPhotoViewer = true
                            },
                            onAdd = { showPhotoPicker = true },
                            onRemove = { id -> photoIds = photoIds - id },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(12.dp))

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Название") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Spacer(Modifier.height(8.dp))

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Описание") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 3
                        )

                        Spacer(Modifier.height(14.dp))

                        Button(
                            onClick = { confirm() },
                            enabled = selectedLat != null && selectedLon != null,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Сохранить точку")
                        }
                    }
                }
            }
        }

        if (showPhotoPicker) {
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                PhotoPickerScreen(
                    nodes = nodes,
                    attachments = attachments,
                    maxSelection = GeoPhotos.slotsLeft(photoIds),
                    excludeIds = photoIds,
                    onBack = { showPhotoPicker = false },
                    onPicked = { picked ->
                        photoIds = (photoIds + picked).distinct().take(GeoPhotos.MAX)
                        showPhotoPicker = false
                        scope.launch { snackbarHostState.showSnackbar("Добавлено фото: ${picked.size}") }
                    }
                )
            }
        }

        if (showPhotoViewer && photoIds.isNotEmpty()) {
            PhotoViewerDialog(
                photoIds = photoIds,
                startIndex = viewerIndex,
                title = title.ifBlank { "Фото геоточки" },
                attachments = attachments,
                onDismiss = { showPhotoViewer = false },
                onRemove = { id ->
                    photoIds = photoIds - id
                    if (photoIds.isEmpty()) showPhotoViewer = false
                },
                onAdd = {
                    showPhotoViewer = false
                    showPhotoPicker = true
                }
            )
        }
    }
}